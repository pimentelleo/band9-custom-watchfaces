# Guia de Publicação na Google Play — BandKit

Checklist pronto para copiar e colar no **Google Play Console** para o lançamento do **BandKit** (`com.pimentel.bandkit`).

---

## 1. Identidade e Pacote

| Campo | Valor |
|---|---|
| **Package ID (`applicationId`)** | `com.pimentel.bandkit` (flavor `play` — definitivo, não muda após publicar) |
| **Package ID GitHub / Obtainium** | `com.pimentel.band9uploader` (flavor `github` — preservado para updates do Obtainium) |
| **Nome no Launcher Android** | `BandKit` |
| **Idiomas suportados no app (8)** | `en` (padrão), `pt-BR`, `es`, `fr`, `de`, `it`, `ru`, `zh-CN` (via `locales_config.xml` + seletor em *Config → Idioma*) |
| **URL da Política de Privacidade** | `https://github.com/pimentelleo/band9-custom-watchfaces/blob/main/PRIVACY.md` |
| **Categoria sugerida** | Ferramentas (*Tools*) |
| **Preço / Anúncios** | Gratuito · **Não contém anúncios** |

---

## 2. Ficha da Loja (Store Listing)

### Português (Brasil) — `pt-BR`
- **Nome do app (26/30 chars):**
  ```text
  BandKit para Band 9 Active
  ```
- **Descrição curta (77/80 chars):**
  ```text
  Companion offline, Watchface Studio, rotação automática e 2FA para Band 9.
  ```
- **Descrição completa:**
  ```text
  BandKit é um aplicativo companion independente, open-source e focado em privacidade para a Xiaomi Smart Band 9 Active — funcionando 100% via Bluetooth Low Energy (BLE) local, sem conta na nuvem, sem rastreadores e sem drenagem de bateria em segundo plano.

  PRINCIPAIS RECURSOS
  • Watchface Studio (55 temas autorais e 222 paletas): crie mostradores personalizados com widgets ao vivo, fontes customizadas (.ttf/.otf), fotos da galeria e GIFs animados.
  • Rotação Automática de Watchfaces: alterne mostradores em rodízio, por dia da semana ou por rotinas de horário — inclusive usando a Galeria do Studio com Slot Dinâmico (ID 96) e proteção contra remoção do 2FA e faces fixadas.
  • Notificações inteligentes: filtre por aplicativo, palavras-chave bloqueadas, tela apagada, dias da semana na regra geral e horários/dias próprios por aplicativo.
  • Chamadas, Música e VoIP: identificador de chamadas na pulseira, controle de mídia e mudo de microfone em chamadas VoIP.
  • Clima (Open-Meteo) com seletor de modelo meteorológico (Auto, ECMWF, ICON, GFS, GEM) e sincronização de Agenda.
  • Autenticador 2FA Offline (TOTP): gere códigos de 6 dígitos direto no relógio, sem depender do celular.
  • Configurações nativas da pulseira: alarmes, menu de apps, levantar o pulso, meta de passos, Não Perturbe bidirecional, sensores (FC, SpO2, estresse) e disparo remoto de câmera via Bluetooth HID.
  • Integração opcional com PC Windows (LAN): controle volume, microfone e receba notificações do PC na rede Wi-Fi local.

  OBSERVAÇÃO IMPORTANTE
  Para conectar via BLE local sem o aplicativo oficial, é necessário informar o endereço MAC e a Auth Key (32 caracteres hex) da sua pulseira — o próprio app inclui um guia passo a passo.

  AVISO LEGAL
  BandKit é um projeto independente e open-source (licença GPL-3.0). Não é afiliado, patrocinado ou endossado pela Xiaomi Inc.
  ```

### English (United States) — `en-US`
- **App Name (25/30 chars):**
  ```text
  BandKit for Band 9 Active
  ```
- **Short Description (76/80 chars):**
  ```text
  Offline companion, Watchface Studio, auto-rotation & 2FA for Band 9 Active.
  ```
- **Full Description:**
  ```text
  BandKit is an independent, open-source, privacy-first companion utility for the Xiaomi Smart Band 9 Active — communicating directly over local encrypted Bluetooth Low Energy (BLE) with no cloud account, no trackers, no ads, and zero idle battery polling.

  KEY FEATURES
  • Watchface Studio (55 original themes & 222 palettes): build custom dials with live widgets, custom TTF/OTF fonts, gallery photos, and animated GIFs.
  • Automatic Watchface Rotation: rotate watchfaces on a schedule, per weekday, or via custom day+time routines — including unlimited Watchface Studio Library dials using a dedicated Dynamic Slot (ID 96) with automatic protection for ROM faces, 2FA, and pinned dials.
  • Smart Notifications: filter by app, blocked keywords, screen-off mode, global weekday schedules, and per-app custom time & weekday overrides.
  • Calls, Media & VoIP Controls: incoming caller ID & call rejection on your band, music controls, and VoIP microphone mute toggle.
  • Weather (Open-Meteo) with forecast model selector (Best Match, ECMWF, ICON, GFS, GEM) and 7-day Calendar sync.
  • Offline 2FA Authenticator (TOTP): generate 6-digit RFC 6238 codes directly on the watch with zero phone dependency.
  • Native Band Settings: alarms, app list ordering, raise-to-wake, step goals, bidirectional Do Not Disturb sync, health sensor toggles, and Bluetooth HID camera shutter.
  • Optional Windows PC Bridge (Local LAN): control PC mic mute/volume and mirror desktop notifications over your own Wi-Fi network.

  SETUP NOTE
  Direct local BLE connection requires your band's MAC address and 32-character hex Auth Key (step-by-step instructions are included inside the app).

  DISCLAIMER
  BandKit is an independent open-source project (GPL-3.0) and is not affiliated with, sponsored by, or endorsed by Xiaomi Inc.
  ```

### Outros 6 idiomas já traduzidos (`fastlane/metadata/android/`)
Os textos prontos de `title.txt` (≤30 chars), `short_description.txt` (≤80 chars) e `full_description.txt` (≤4000 chars), junto com `icon.png` e `featureGraphic.png`, já estão disponíveis nas pastas:
- **Espanhol:** `fastlane/metadata/android/es-ES/`
- **Francês:** `fastlane/metadata/android/fr-FR/`
- **Alemão:** `fastlane/metadata/android/de-DE/`
- **Italiano:** `fastlane/metadata/android/it-IT/`
- **Russo:** `fastlane/metadata/android/ru-RU/`
- **Chinês Simplificado:** `fastlane/metadata/android/zh-CN/`

> **Dica para gravar os vídeos de revisão do Google Play:** vá em **Config → Idioma do aplicativo → English** antes de filmar. A interface inteira muda na hora para inglês, facilitando muito a aprovação pelos revisores do Google!

---

## 3. Assets Gráficos Prontos

Gerados em `docs/play-store/` e `docs/screenshots/`:
- **Ícone de alta resolução (512×512 PNG):** `docs/play-store/icon_512x512.png`
- **Gráfico de recursos / Feature Graphic (1024×500 PNG):** `docs/play-store/feature_graphic_1024x500.png`
- **Screenshots de telefone:** `docs/screenshots/01_home_dashboard.png` até `06_studio_gif_editor.png` *(dica: confira se não aparecem marcas de terceiros nos prints ou tire 4–6 prints novos com o cabeçalho já atualizado para **BandKit**).*

---

## 4. Formulário Segurança dos Dados (Data Safety)

Respostas exatas alinhadas ao código real e à `PRIVACY.md`:

- **Seu app coleta ou compartilha algum tipo de dado obrigatório do usuário?**
  - **Sim** *(motivo: quando o usuário ativa o recurso opcional de Clima com localização automática, coordenadas aproximadas são enviadas à API pública Open-Meteo — declarar isso evita rejeição por inconsistência).*
- **Todos os dados coletados são criptografados em trânsito?** → **Sim** (HTTPS/TLS).
- **Você oferece uma forma de os usuários solicitarem a exclusão de dados?** → **Não se aplica / Não cria conta** (nenhum dado é mantido em servidor próprio; tudo é transitório ou local).
- **Tipos de dados marcados:**
  - **Localização → Localização aproximada (*Approximate location*):**
    - Coletado? **Sim** (somente para funcionalidade do app — previsão do tempo Open-Meteo)
    - Compartilhado com terceiros? **Não** (usado apenas como provedor de API meteorológica sob requisição direta do usuário, sem fins de publicidade/perfilamento)
    - Processamento efêmero (*ephemeral*)? **Sim**
    - Opcional? **Sim** (o usuário pode usar o app inteiro sem conceder localização ou digitar cidade fixa)
    - Finalidade: **Funcionalidade do app (*App functionality*)**
  - **Demais categorias (contatos, registro de chamadas, notificações, calendário, câmera):** **Não coletados** pelo desenvolvedor (processados 100% localmente em memória e enviados apenas via BLE local à pulseira do próprio usuário).

---

## 5. Declarações de Permissões Sensíveis (App Content)

### A. Foreground Service (`FOREGROUND_SERVICE_CONNECTED_DEVICE`)
- **Finalidade:** Manter conexão Bluetooth Low Energy (BLE) passiva com a pulseira pareada via `CompanionDeviceManager` para encaminhar notificações, chamadas, controle de mídia, clima e rotação de watchfaces.
- **Texto sugerido (EN):**
  > BandKit is a Bluetooth LE wearable companion app for the Xiaomi Smart Band 9 Active. It uses `connectedDevice` foreground service together with Android CompanionDeviceManager (`REQUEST_COMPANION_PROFILE_WATCH`) to maintain a persistent encrypted BLE GATT connection with the user's paired smart band for real-time notification forwarding, incoming call alerts, media controls, and watchface syncing.
- **Vídeo curto (15–30s):** mostrar o app conectando na Band 9 Active, a notificação silenciosa `"BandKit · Conectada"` na barra de status e uma ação em tempo real (ex.: enviar notificação de teste ou trocar watchface) refletindo na pulseira física.

### B. Permissão Restrita `READ_CALL_LOG` (Call Log Permission Declaration)
- **Exceção oficial a selecionar:** **Connected device companion apps** (*"Enable sending and receiving calls and call notifications on paired wearable/connected devices"*).
- **Texto sugerido (EN):**
  > BandKit is a connected wearable companion app for the Xiaomi Smart Band 9 Active. `READ_CALL_LOG` (along with `READ_PHONE_STATE` and `READ_CONTACTS`) is strictly optional and used only when the user enables "Incoming call alerts" so Android provides the incoming caller phone number in memory to display caller ID on the paired smart band via local BLE. Call logs are never stored, logged to disk, or transmitted off the device.
- **Vídeo curto (20–40s, filmado mostrando celular + pulseira juntos):**
  1. Abrir o BandKit → aba **Recursos** → ligar **Alertas de chamadas** e conceder a permissão de chamadas no diálogo do Android.
  2. Fazer uma ligação real de outro telefone para o celular.
  3. Mostrar o nome/número de quem está ligando aparecendo na tela da Band 9 Active e opcionalmente recusar a chamada pela pulseira.

---

## 6. Como gerar e subir o `.aab` assinado

1. **Via GitHub Actions (recomendado):** sempre que subir uma nova versão para `main`, o workflow `.github/workflows/release.yml` compila automaticamente:
   - `band9-companion-vX.Y.Z.apk` (publicado no GitHub Releases para Obtainium)
   - **`bandkit-play-vX.Y.Z.aab`** (salvo como *Artifact* `bandkit-play-bundle-vX.Y.Z` na página da execução do GitHub Actions).
2. **Ou localmente:**
   ```powershell
   $env:KEYSTORE_PATH="caminho\para\release.jks"
   $env:KEYSTORE_PASSWORD="..."
   $env:KEY_ALIAS="..."
   $env:KEY_PASSWORD="..."
   ./gradlew --no-daemon bundlePlayRelease
   ```
   Saída: `app/build/outputs/bundle/playRelease/app-play-release.aab`.
3. **Play App Signing:** como `com.pimentel.bandkit` é um pacote novo na Play Store (separado do `com.pimentel.band9uploader` do Obtainium), basta aceitar a opção padrão **"Deixar o Google gerenciar e proteger sua chave de assinatura de app"** — a sua `release.jks` vira automaticamente a *Upload Key*.
4. **Conta pessoal nova (Teste Fechado obrigatório):**
   - Suba o primeiro `.aab` na faixa **Teste fechado (Closed testing)**;
   - Convide pelo menos **12 testadores** (por e-mail ou Google Group) e mantenha-os inscritos por **14 dias corridos**;
   - Ao final dos 14 dias, solicite acesso à **Produção** no Play Console.
