package main

import (
	"bytes"
	"encoding/binary"
	"image"
	"image/color"
	"image/png"
	"math"
	"os"
	"path/filepath"
)

// BuildAppIconICO generates a crisp multi-resolution Windows .ico (32x32, 64x64, 128x128)
// using embedded PNG frames (supported by Windows Vista/7/10/11) with the Band 9 Companion
// Chrono Mint badge + microphone emblem. Pure stdlib, zero external assets required.
func BuildAppIconICO() ([]byte, error) {
	sizes := []int{32, 64, 128}
	frames := make([][]byte, 0, len(sizes))
	for _, sz := range sizes {
		img := renderAppIconFrame(sz)
		var buf bytes.Buffer
		if err := png.Encode(&buf, img); err != nil {
			return nil, err
		}
		frames = append(frames, buf.Bytes())
	}

	var out bytes.Buffer
	// ICONDIR header: reserved(0), type(1 = ICO), count
	_ = binary.Write(&out, binary.LittleEndian, uint16(0))
	_ = binary.Write(&out, binary.LittleEndian, uint16(1))
	_ = binary.Write(&out, binary.LittleEndian, uint16(len(frames)))

	offset := uint32(6 + 16*len(frames))
	for i, sz := range sizes {
		b := byte(sz)
		if sz >= 256 {
			b = 0
		}
		out.WriteByte(b) // width
		out.WriteByte(b) // height
		out.WriteByte(0) // palette count
		out.WriteByte(0) // reserved
		_ = binary.Write(&out, binary.LittleEndian, uint16(1))              // color planes
		_ = binary.Write(&out, binary.LittleEndian, uint16(32))             // bits per pixel
		_ = binary.Write(&out, binary.LittleEndian, uint32(len(frames[i]))) // bytes in resource
		_ = binary.Write(&out, binary.LittleEndian, offset)                 // image offset
		offset += uint32(len(frames[i]))
	}
	for _, frame := range frames {
		out.Write(frame)
	}
	return out.Bytes(), nil
}

func WriteAppIconICO(path string) error {
	data, err := BuildAppIconICO()
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	if existing, err := os.ReadFile(path); err == nil && bytes.Equal(existing, data) {
		return nil
	}
	return os.WriteFile(path, data, 0o644)
}

func renderAppIconFrame(sz int) *image.NRGBA {
	img := image.NewNRGBA(image.Rect(0, 0, sz, sz))
	fSz := float64(sz)
	cx := (fSz - 1) / 2.0
	cy := (fSz - 1) / 2.0
	rOuter := fSz * 0.46
	rRingIn := fSz * 0.375

	bgDark := color.NRGBA{0x14, 0x1A, 0x21, 0xFF}
	bgInner := color.NRGBA{0x0C, 0x10, 0x15, 0xFF}
	mint := color.NRGBA{0x5C, 0xE0, 0x8C, 0xFF}
	gold := color.NRGBA{0xE3, 0xBC, 0x67, 0xFF}

	// Draw anti-aliased circular Chrono badge + centered microphone silhouette
	for y := 0; y < sz; y++ {
		for x := 0; x < sz; x++ {
			dx := float64(x) - cx
			dy := float64(y) - cy
			dist := math.Hypot(dx, dy)

			// Outer alpha coverage
			outerCov := clamp01(rOuter - dist + 0.6)
			if outerCov <= 0 {
				continue
			}

			// Base fill: mint ring on perimeter, dark dial inside
			ringCov := clamp01(dist - rRingIn + 0.5)
			col := blendNRGBA(bgInner, bgDark, clamp01((dist/(rRingIn+1))*0.8))
			col = blendNRGBA(col, mint, ringCov)

			// Normalized coordinates [-1, 1] inside dial
			nx := dx / rRingIn
			ny := dy / rRingIn

			// Microphone capsule (rounded vertical pill at center-top)
			capW := 0.22
			capTop := -0.44
			capBot := 0.04
			capY := math.Max(capTop, math.Min(capBot, ny))
			capDist := math.Hypot(nx, ny-capY)
			if capDist <= capW+0.04 {
				cov := clamp01((capW - capDist + 0.04) / 0.08)
				col = blendNRGBA(col, color.NRGBA{0xF0, 0xF5, 0xF2, 0xFF}, cov)
			}

			// Microphone U-cradle arc (lower semicircle around capsule)
			if ny >= -0.06 {
				arcDist := math.Abs(math.Hypot(nx, ny-0.02) - 0.36)
				if arcDist <= 0.085 {
					cov := clamp01((0.065 - arcDist + 0.02) / 0.04)
					col = blendNRGBA(col, gold, cov)
				}
			}

			// Stand stem + base
			if math.Abs(nx) <= 0.075 && ny >= 0.36 && ny <= 0.62 {
				col = gold
			}
			if math.Abs(nx) <= 0.28 && ny >= 0.57 && ny <= 0.67 {
				col = gold
			}

			col.A = uint8(math.Round(outerCov * 255.0))
			img.SetNRGBA(x, y, col)
		}
	}
	return img
}

// GenerateMSIXAssets renders all high-DPI PNG tile/logo assets required by Microsoft Store
// MSIX AppxManifest.xml (StoreLogo, Square44x44Logo + unplated taskbar targets, Square150x150Logo,
// and Wide310x150Logo) into outDir.
func GenerateMSIXAssets(outDir string) error {
	if err := os.MkdirAll(outDir, 0o755); err != nil {
		return err
	}
	squareSpecs := []struct {
		name string
		size int
	}{
		{"StoreLogo.png", 50},
		{"StoreLogo.scale-200.png", 100},
		{"Square44x44Logo.png", 44},
		{"Square44x44Logo.scale-200.png", 88},
		{"Square44x44Logo.targetsize-48.png", 48},
		{"Square44x44Logo.targetsize-48_altform-unplated.png", 48},
		{"Square44x44Logo.targetsize-256_altform-unplated.png", 256},
		{"Square150x150Logo.png", 150},
		{"Square150x150Logo.scale-200.png", 300},
	}
	for _, spec := range squareSpecs {
		img := renderAppIconFrame(spec.size)
		if err := writePNGFile(filepath.Join(outDir, spec.name), img); err != nil {
			return err
		}
	}
	wideSpecs := []struct {
		name string
		w, h int
	}{
		{"Wide310x150Logo.png", 310, 150},
		{"Wide310x150Logo.scale-200.png", 620, 300},
	}
	for _, spec := range wideSpecs {
		img := renderWideTile(spec.w, spec.h)
		if err := writePNGFile(filepath.Join(outDir, spec.name), img); err != nil {
			return err
		}
	}
	return nil
}

func renderWideTile(w, h int) *image.NRGBA {
	canvas := image.NewNRGBA(image.Rect(0, 0, w, h))
	bg := color.NRGBA{0x0A, 0x0D, 0x10, 0xFF}
	for y := 0; y < h; y++ {
		for x := 0; x < w; x++ {
			canvas.SetNRGBA(x, y, bg)
		}
	}
	emblemSz := int(math.Round(float64(h) * 0.72))
	emblem := renderAppIconFrame(emblemSz)
	ox := (w - emblemSz) / 2
	oy := (h - emblemSz) / 2
	for y := 0; y < emblemSz; y++ {
		for x := 0; x < emblemSz; x++ {
			c := emblem.NRGBAAt(x, y)
			if c.A == 0 {
				continue
			}
			a := float64(c.A) / 255.0
			blended := blendNRGBA(bg, c, a)
			canvas.SetNRGBA(ox+x, oy+y, blended)
		}
	}
	return canvas
}

func writePNGFile(path string, img image.Image) error {
	var buf bytes.Buffer
	if err := png.Encode(&buf, img); err != nil {
		return err
	}
	return os.WriteFile(path, buf.Bytes(), 0o644)
}

func clamp01(v float64) float64 {
	if v < 0 {
		return 0
	}
	if v > 1 {
		return 1
	}
	return v
}

func blendNRGBA(a, b color.NRGBA, t float64) color.NRGBA {
	t = clamp01(t)
	return color.NRGBA{
		R: uint8(math.Round(float64(a.R)*(1-t) + float64(b.R)*t)),
		G: uint8(math.Round(float64(a.G)*(1-t) + float64(b.G)*t)),
		B: uint8(math.Round(float64(a.B)*(1-t) + float64(b.B)*t)),
		A: 0xFF,
	}
}
