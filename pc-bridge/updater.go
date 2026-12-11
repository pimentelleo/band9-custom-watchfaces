package main

import (
	"crypto/sha256"
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	defaultLatestReleaseAPI = "https://api.github.com/repos/pimentelleo/band9-custom-watchfaces/releases/latest"
	maxUpdaterExeBytes      = 50 * 1024 * 1024 // 50 MB safety cap
	maxUpdaterHashBytes     = 4096
)

type UpdateState struct {
	Status         string `json:"status"` // idle, checking, up_to_date, available, downloading, installing, error
	CurrentVersion string `json:"currentVersion"`
	LatestVersion  string `json:"latestVersion,omitempty"`
	LatestTag      string `json:"latestTag,omitempty"`
	ReleaseURL     string `json:"releaseUrl,omitempty"`
	AssetName      string `json:"assetName,omitempty"`
	AssetURL       string `json:"-"`
	Sha256URL      string `json:"-"`
	LastError      string `json:"lastError,omitempty"`
	CheckedAt      string `json:"checkedAt,omitempty"`
}

type githubRelease struct {
	TagName string        `json:"tag_name"`
	HTMLURL string        `json:"html_url"`
	Draft   bool          `json:"draft"`
	Assets  []githubAsset `json:"assets"`
}

type githubAsset struct {
	Name               string `json:"name"`
	BrowserDownloadURL string `json:"browser_download_url"`
	Size               int64  `json:"size"`
}

type Updater struct {
	mu                sync.Mutex
	state             UpdateState
	currentVersion    string
	apiURL            string
	allowInsecureTest bool
	tempDir           string
	launchFn          func(exePath string) error
	onChange          func(st UpdateState, notifyBalloon bool, title, body string)
}

func NewUpdater(onChange func(st UpdateState, notifyBalloon bool, title, body string)) *Updater {
	return &Updater{
		currentVersion: AppVersion,
		apiURL:         defaultLatestReleaseAPI,
		state: UpdateState{
			Status:         "idle",
			CurrentVersion: AppVersion,
		},
		launchFn: func(exePath string) error {
			return exec.Command(exePath).Start()
		},
		onChange: onChange,
	}
}

func (u *Updater) State() UpdateState {
	u.mu.Lock()
	defer u.mu.Unlock()
	return u.state
}

func (u *Updater) httpClient(timeout time.Duration) *http.Client {
	return &http.Client{
		Timeout: timeout,
		CheckRedirect: func(req *http.Request, via []*http.Request) error {
			if len(via) >= 6 {
				return fmt.Errorf("too many redirects")
			}
			if !isAllowedUpdateURL(req.URL.String(), u.allowInsecureTest) {
				return fmt.Errorf("blocked redirect host: %s", req.URL.Host)
			}
			return nil
		},
	}
}

// CheckNow queries GitHub Releases once (no polling!) and updates the cached state.
func (u *Updater) CheckNow(userInitiated bool) (UpdateState, error) {
	u.mu.Lock()
	if u.state.Status == "checking" || u.state.Status == "downloading" || u.state.Status == "installing" {
		st := u.state
		u.mu.Unlock()
		return st, nil
	}
	u.state.Status = "checking"
	u.state.LastError = ""
	stChecking := u.state
	u.mu.Unlock()
	u.notify(stChecking, false, "", "")

	if !isAllowedUpdateURL(u.apiURL, u.allowInsecureTest) {
		return u.failState("URL de atualização inválida", userInitiated)
	}

	req, err := http.NewRequest(http.MethodGet, u.apiURL, nil)
	if err != nil {
		return u.failState("Erro ao criar requisição", userInitiated)
	}
	req.Header.Set("User-Agent", "Band9PcBridge/"+u.currentVersion)
	req.Header.Set("Accept", "application/vnd.github+json")

	resp, err := u.httpClient(10 * time.Second).Do(req)
	if err != nil {
		return u.failState("Sem conexão com o GitHub", userInitiated)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		return u.failState(fmt.Sprintf("GitHub retornou HTTP %d", resp.StatusCode), userInitiated)
	}

	var rel githubRelease
	if err := json.NewDecoder(io.LimitReader(resp.Body, 512*1024)).Decode(&rel); err != nil {
		return u.failState("Resposta inválida do GitHub", userInitiated)
	}

	latestTag := strings.TrimSpace(rel.TagName)
	latestVer := strings.TrimPrefix(strings.TrimPrefix(latestTag, "v"), "V")
	checkedAt := time.Now().Format("15:04")

	exeAsset, shaAsset := selectWindowsReleaseAssets(rel.Assets)
	if latestVer == "" || rel.Draft || compareSemver(latestVer, u.currentVersion) <= 0 || exeAsset == nil || shaAsset == nil {
		u.mu.Lock()
		u.state = UpdateState{
			Status:         "up_to_date",
			CurrentVersion: u.currentVersion,
			LatestVersion:  latestVer,
			LatestTag:      latestTag,
			ReleaseURL:     rel.HTMLURL,
			CheckedAt:      checkedAt,
		}
		st := u.state
		u.mu.Unlock()
		if userInitiated {
			u.notify(st, true, "Band 9 PC Bridge atualizado", fmt.Sprintf("Você já está na versão mais recente (v%s).", u.currentVersion))
		} else {
			u.notify(st, false, "", "")
		}
		return st, nil
	}

	if !isAllowedUpdateURL(exeAsset.BrowserDownloadURL, u.allowInsecureTest) ||
		!isAllowedUpdateURL(shaAsset.BrowserDownloadURL, u.allowInsecureTest) {
		return u.failState("URL do arquivo fora do GitHub", userInitiated)
	}

	u.mu.Lock()
	u.state = UpdateState{
		Status:         "available",
		CurrentVersion: u.currentVersion,
		LatestVersion:  latestVer,
		LatestTag:      latestTag,
		ReleaseURL:     rel.HTMLURL,
		AssetName:      exeAsset.Name,
		AssetURL:       exeAsset.BrowserDownloadURL,
		Sha256URL:      shaAsset.BrowserDownloadURL,
		CheckedAt:      checkedAt,
	}
	st := u.state
	u.mu.Unlock()

	u.notify(
		st,
		true,
		fmt.Sprintf("Atualização disponível: v%s", latestVer),
		fmt.Sprintf("Clique direito no ícone da bandeja → 'Atualizar agora (v%s)' para instalar.", latestVer),
	)
	return st, nil
}

// InstallUpdate downloads the pending release .exe, verifies its SHA-256 against the release's
// .sha256 asset and PE MZ header, and launches it so SelfInstallAndRelaunch performs the upgrade.
func (u *Updater) InstallUpdate() error {
	u.mu.Lock()
	if u.state.Status == "downloading" || u.state.Status == "installing" {
		u.mu.Unlock()
		return fmt.Errorf("atualização já em andamento")
	}
	if u.state.Status != "available" || u.state.AssetURL == "" || u.state.Sha256URL == "" {
		u.mu.Unlock()
		st, err := u.CheckNow(true)
		if err != nil {
			return err
		}
		if st.Status != "available" {
			return nil
		}
		u.mu.Lock()
	}
	targetTag := u.state.LatestTag
	targetVer := u.state.LatestVersion
	assetName := u.state.AssetName
	assetURL := u.state.AssetURL
	shaURL := u.state.Sha256URL
	u.state.Status = "downloading"
	u.state.LastError = ""
	stDown := u.state
	u.mu.Unlock()

	u.notify(stDown, true, fmt.Sprintf("Baixando v%s...", targetVer), "Verificando integridade SHA-256 antes de instalar.")

	// 1. Download and parse expected SHA-256 hash
	expectedHash, err := u.fetchExpectedSha256(shaURL)
	if err != nil {
		_, _ = u.failState("Falha ao validar SHA-256: "+err.Error(), true)
		return err
	}

	// 2. Download .exe to safe temp path while hashing on the fly
	safeName := filepath.Base(assetName)
	if !strings.HasPrefix(strings.ToLower(safeName), "band9-pc-bridge") || !strings.HasSuffix(strings.ToLower(safeName), ".exe") {
		safeName = fmt.Sprintf("band9-pc-bridge-%s-windows-x64.exe", sanitizeTagForFilename(targetTag))
	}
	baseTemp := u.tempDir
	if baseTemp == "" {
		baseTemp = os.TempDir()
	}
	destPath := filepath.Join(baseTemp, safeName)

	if err := u.downloadAndVerifyExe(assetURL, destPath, expectedHash); err != nil {
		_ = os.Remove(destPath)
		_, _ = u.failState("Falha no download: "+err.Error(), true)
		return err
	}

	u.mu.Lock()
	u.state.Status = "installing"
	stInst := u.state
	u.mu.Unlock()
	u.notify(stInst, true, fmt.Sprintf("Instalando v%s...", targetVer), "O Band 9 PC Bridge vai reiniciar automaticamente.")

	if err := u.launchFn(destPath); err != nil {
		_ = os.Remove(destPath)
		_, _ = u.failState("Não foi possível iniciar a nova versão", true)
		return err
	}
	return nil
}

func (u *Updater) fetchExpectedSha256(shaURL string) (string, error) {
	if !isAllowedUpdateURL(shaURL, u.allowInsecureTest) {
		return "", fmt.Errorf("URL de hash bloqueada")
	}
	req, err := http.NewRequest(http.MethodGet, shaURL, nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", "Band9PcBridge/"+u.currentVersion)
	resp, err := u.httpClient(15 * time.Second).Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, maxUpdaterHashBytes))
	if err != nil {
		return "", err
	}
	return parseSha256Text(string(raw))
}

func (u *Updater) downloadAndVerifyExe(assetURL, destPath, expectedHash string) error {
	if !isAllowedUpdateURL(assetURL, u.allowInsecureTest) {
		return fmt.Errorf("URL do binário bloqueada")
	}
	req, err := http.NewRequest(http.MethodGet, assetURL, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", "Band9PcBridge/"+u.currentVersion)
	resp, err := u.httpClient(90 * time.Second).Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("HTTP %d", resp.StatusCode)
	}

	out, err := os.OpenFile(destPath, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o755)
	if err != nil {
		return err
	}
	hasher := sha256.New()
	n, copyErr := io.Copy(io.MultiWriter(out, hasher), io.LimitReader(resp.Body, maxUpdaterExeBytes+1))
	closeErr := out.Close()
	if copyErr != nil {
		return copyErr
	}
	if closeErr != nil {
		return closeErr
	}
	if n > maxUpdaterExeBytes {
		return fmt.Errorf("arquivo excede o limite de segurança")
	}
	if n < 2 {
		return fmt.Errorf("arquivo baixado vazio")
	}

	actualHash := hex.EncodeToString(hasher.Sum(nil))
	if len(actualHash) != len(expectedHash) || subtle.ConstantTimeCompare([]byte(actualHash), []byte(expectedHash)) != 1 {
		return fmt.Errorf("checksum SHA-256 inválido")
	}

	// Verify Windows PE executable magic header ('M','Z')
	f, err := os.Open(destPath)
	if err != nil {
		return err
	}
	var magic [2]byte
	_, err = io.ReadFull(f, magic[:])
	_ = f.Close()
	if err != nil || magic[0] != 'M' || magic[1] != 'Z' {
		return fmt.Errorf("binário não é um executável Windows válido")
	}
	return nil
}

func (u *Updater) failState(msg string, showBalloon bool) (UpdateState, error) {
	u.mu.Lock()
	u.state.Status = "error"
	u.state.LastError = msg
	u.state.CheckedAt = time.Now().Format("15:04")
	st := u.state
	u.mu.Unlock()
	u.notify(st, showBalloon, "Erro na atualização", msg)
	return st, fmt.Errorf("%s", msg)
}

func (u *Updater) notify(st UpdateState, balloon bool, title, body string) {
	if u.onChange != nil {
		u.onChange(st, balloon, title, body)
	}
}

func selectWindowsReleaseAssets(assets []githubAsset) (exeAsset *githubAsset, shaAsset *githubAsset) {
	for i := range assets {
		low := strings.ToLower(assets[i].Name)
		if strings.HasPrefix(low, "band9-pc-bridge-") && strings.HasSuffix(low, "-windows-x64.exe") {
			exeAsset = &assets[i]
			break
		}
	}
	if exeAsset == nil {
		return nil, nil
	}
	wantSha := strings.ToLower(exeAsset.Name + ".sha256")
	for i := range assets {
		if strings.ToLower(assets[i].Name) == wantSha {
			shaAsset = &assets[i]
			break
		}
	}
	return exeAsset, shaAsset
}

func parseSha256Text(raw string) (string, error) {
	fields := strings.Fields(strings.TrimSpace(raw))
	if len(fields) == 0 {
		return "", fmt.Errorf("arquivo .sha256 vazio")
	}
	h := strings.ToLower(fields[0])
	if len(h) != 64 {
		return "", fmt.Errorf("formato SHA-256 inválido")
	}
	if _, err := hex.DecodeString(h); err != nil {
		return "", fmt.Errorf("SHA-256 não hexadecimal")
	}
	return h, nil
}

func isAllowedUpdateURL(raw string, allowInsecureTest bool) bool {
	u, err := url.Parse(strings.TrimSpace(raw))
	if err != nil || u.Host == "" {
		return false
	}
	host := strings.ToLower(u.Hostname())
	if allowInsecureTest && (host == "127.0.0.1" || host == "localhost") && (u.Scheme == "http" || u.Scheme == "https") {
		return true
	}
	if u.Scheme != "https" {
		return false
	}
	switch host {
	case "api.github.com",
		"github.com",
		"objects.githubusercontent.com",
		"release-assets.githubusercontent.com",
		"github-releases.githubusercontent.com":
		return true
	default:
		return strings.HasSuffix(host, ".githubusercontent.com")
	}
}

// compareSemver compares two semantic versions like "2.15.0" and "v2.14.2".
// Returns >0 if a > b, <0 if a < b, 0 if equal.
func compareSemver(a, b string) int {
	pa := parseSemverTuple(a)
	pb := parseSemverTuple(b)
	for i := 0; i < 3; i++ {
		if pa[i] != pb[i] {
			if pa[i] > pb[i] {
				return 1
			}
			return -1
		}
	}
	return 0
}

func parseSemverTuple(v string) [3]int {
	v = strings.TrimSpace(v)
	v = strings.TrimPrefix(strings.TrimPrefix(v, "v"), "V")
	if idx := strings.IndexAny(v, "-+"); idx >= 0 {
		v = v[:idx]
	}
	parts := strings.Split(v, ".")
	var out [3]int
	for i := 0; i < 3 && i < len(parts); i++ {
		if n, err := strconv.Atoi(parts[i]); err == nil && n >= 0 {
			out[i] = n
		}
	}
	return out
}

func sanitizeTagForFilename(tag string) string {
	var b strings.Builder
	for _, r := range tag {
		if (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') || r == '.' || r == '-' || r == '_' {
			b.WriteRune(r)
		}
	}
	if b.Len() == 0 {
		return "latest"
	}
	return b.String()
}
