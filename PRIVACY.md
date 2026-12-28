# Privacy Policy — BandKit & Band 9 PC Bridge

**Last updated:** December 28, 2026  
**Publisher:** Leonardo Araujo Pimentel  
**Android Package IDs:** `com.pimentel.bandkit` (Google Play) / `com.pimentel.band9uploader` (GitHub / Obtainium)  
**Repository:** https://github.com/pimentelleo/band9-custom-watchfaces

*BandKit is an independent, open-source (GPL-3.0) companion utility for the Xiaomi Smart Band 9 Active. It is not affiliated with, sponsored by, or endorsed by Xiaomi Inc.*

---

## English

**BandKit** (Android) and **Band 9 PC Bridge** (Windows MSIX) are local-first, open-source utilities designed to connect your Android smartphone and Windows PC directly to your Xiaomi Smart Band 9 Active over Bluetooth Low Energy (BLE) and your own local Wi-Fi network (LAN).

### 1. Data We Collect
- **We operate no developer backend servers.** Neither BandKit nor Band 9 PC Bridge collects, sells, or transmits analytics, crash telemetry, advertising IDs, account credentials, or personal profiles to the developer.
- All core wearable features (BLE connection, notifications, calls, calendar, music control, watchface studio, watchface rotation, and offline 2FA TOTP) run **100% locally on your device**.

### 2. Optional Third-Party Network Requests (User-Initiated Only)
Certain optional features make direct HTTPS requests to third-party public APIs **only when explicitly enabled by the user**:
- **Weather Forecast (Open-Meteo):** When the Weather feature is enabled, BandKit sends either the city name you typed or your approximate location coordinates (latitude/longitude, rounded/coarse) directly to Open-Meteo (`geocoding-api.open-meteo.com` and `api.open-meteo.com`) to fetch local weather conditions and forecasts for your band. No personal identifier or account token is sent.
- **GIF & Sticker Search (GIPHY / Klipy — Bring Your Own Key):** Only when you explicitly configure your own personal GIPHY or Klipy API key inside Watchface Studio and enter a search query, that query is sent directly to the chosen provider (`api.giphy.com` or `api.klipy.com`) to retrieve stickers/GIFs.
- **GitHub Releases Check (Optional):** When you tap the PC Bridge download button, BandKit queries GitHub (`api.github.com`) solely to locate the latest signed Windows PC Bridge installer link.

### 3. How Android Permissions Are Used
All sensitive permissions are optional and requested only when you enable the corresponding feature:
- **Bluetooth (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`) & Companion Device Manager (`REQUEST_COMPANION_PROFILE_WATCH`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`):** Used solely to pair, maintain a low-power encrypted BLE connection, and sync time, fitness, alarms, settings, and watchfaces with your Band 9 Active.
- **Notification Access (`NotificationListenerService`):** Reads notification titles, bodies, and dismissal events strictly in memory for apps you explicitly allow, solely to forward alerts and dismiss states over local BLE to your paired band (and detect active Google Maps navigation or VoIP call mute controls). Notification text is never stored on disk or uploaded.
- **Phone State, Call Log, Contacts & Call Control (`READ_PHONE_STATE`, `READ_CALL_LOG`, `READ_CONTACTS`, `ANSWER_PHONE_CALLS`):** Used solely while the Calls feature is enabled to resolve incoming caller names/numbers in memory and display/reject incoming calls on your connected band. Call logs and contacts are never saved, shared, or transmitted off your device.
- **Calendar (`READ_CALENDAR`):** Used solely while Calendar sync is enabled to read upcoming 7-day events locally and send them over encrypted BLE to your paired band.
- **Approximate Location (`ACCESS_COARSE_LOCATION`):** Optional, never used for BLE scanning (`neverForLocation`) and never polled in the background for tracking. Used only if you enable "Automatic city" in Weather to fetch your current coarse coordinates for Open-Meteo forecasts.
- **Camera (`CAMERA`):** Used strictly on-device to scan QR codes for pairing your local Windows PC Bridge (`band9pc://`) or importing offline 2FA (`otpauth://`) accounts. No photos or videos are recorded or uploaded.
- **Do Not Disturb Policy (`ACCESS_NOTIFICATION_POLICY`):** Optional; used solely to mirror Do Not Disturb status locally between your Android phone and paired band.

### 4. How Windows PC Bridge Permissions Are Used
- **Windows Notifications (`userNotificationListener`):** Reads titles, message text, and dismissals strictly in memory for user-selected apps to forward them over your private LAN (PIN-authenticated) to your paired Android phone and band.
- **Audio & Microphone Control (Windows WASAPI):** Reads/toggles active microphone mute status and adjusts master volume locally when triggered from your band. No audio is ever recorded or transmitted.
- **Local Network (`privateNetworkClientServer`):** Listens exclusively on your local LAN (ports `8942/TCP` and `8943/UDP`) for PIN-authenticated requests from your paired phone.

### 5. Local Storage & Data Deletion
- App preferences, saved Watchface Studio projects, your Band Auth Key, PC Bridge PIN, and offline 2FA TOTP secrets are stored exclusively inside the app's private on-device storage (`allowBackup="false"` on Android). Sensitive secrets (MAC, Auth Key, PC Bridge PIN, 2FA seeds, and BYOK GIF keys) are never included in JSON config backup exports.
- **Deleting Your Data:** Because no data is stored on developer servers, clearing app storage or uninstalling the app permanently removes all local data from your device.

### 6. Contact
For privacy inquiries or support, open an issue at:  
https://github.com/pimentelleo/band9-custom-watchfaces/issues

---

## Português (Brasil)

O **BandKit** (Android) e o **Band 9 PC Bridge** (Windows MSIX) são aplicativos open-source (GPL-3.0) focados em privacidade e funcionamento local, criados para conectar seu celular Android e seu PC Windows diretamente à Xiaomi Smart Band 9 Active via Bluetooth Low Energy (BLE) e rede Wi-Fi local (LAN).

*O BandKit é um aplicativo independente e open-source, não afiliado, patrocinado ou endossado pela Xiaomi.*

### 1. Dados Coletados pelo Desenvolvedor
- **Nenhum servidor próprio.** Nem o BandKit nem o Band 9 PC Bridge coletam, vendem ou transmitem dados pessoais, analytics, telemetria, métricas de uso, identificadores de publicidade ou contas de usuário para o desenvolvedor.
- Todos os recursos principais da pulseira (BLE, notificações, chamadas, agenda, música, Watchface Studio, rotação de watchfaces e 2FA TOTP offline) funcionam **100% localmente no seu dispositivo**.

### 2. Requisições de Rede Opcionais a Terceiros (Somente se Ativadas pelo Usuário)
Alguns recursos opcionais fazem consultas HTTPS diretas a APIs públicas **apenas quando explicitamente ativados por você**:
- **Previsão do Tempo (Open-Meteo):** Quando o Clima está ativado, o BandKit envia o nome da cidade informada ou coordenadas aproximadas (latitude/longitude) diretamente à API **Open-Meteo** (`geocoding-api.open-meteo.com` e `api.open-meteo.com`) para obter a previsão exibida na pulseira, sem envio de identificadores pessoais.
- **Busca de GIFs e Stickers (GIPHY / Klipy — Chave Própria / BYOK):** Apenas se você cadastrar sua própria chave de API do GIPHY ou Klipy no Watchface Studio e digitar uma busca, o termo pesquisado é enviado diretamente ao provedor escolhido.
- **Download do PC Bridge (GitHub):** Ao tocar para baixar o instalador do PC Bridge para Windows, o app consulta o GitHub (`api.github.com`) apenas para localizar o link oficial da versão mais recente.

### 3. Uso das Permissões no Android
Todas as permissões sensíveis são opcionais e solicitadas apenas ao ativar o recurso correspondente:
- **Bluetooth (`BLUETOOTH_SCAN` com `neverForLocation`, `BLUETOOTH_CONNECT`) e Companion Device Manager (`FOREGROUND_SERVICE_CONNECTED_DEVICE`):** Usados exclusivamente para parear, manter conexão BLE criptografada de baixo consumo e sincronizar hora, passos, alarmes, ajustes e watchfaces com a Band 9 Active.
- **Acesso às Notificações (`NotificationListenerService`):** Lê título, texto e remoção de notificações estritamente em memória apenas dos aplicativos autorizados por você, para encaminhar à pulseira via BLE local (além de detectar navegação do Google Maps e controles de mudo VoIP). Nenhum conteúdo de notificação é salvo em disco ou enviado a servidores.
- **Chamadas, Registro de Chamadas e Contatos (`READ_PHONE_STATE`, `READ_CALL_LOG`, `READ_CONTACTS`, `ANSWER_PHONE_CALLS`):** Usados exclusivamente quando o alerta de chamadas está ativado para identificar em memória o nome/número de quem está ligando e permitir exibir ou recusar chamadas na pulseira pareada. Registros de chamadas e contatos nunca são armazenados nem enviados fora do aparelho.
- **Agenda (`READ_CALENDAR`):** Usada apenas quando a sincronização de Agenda está ativada para ler eventos locais dos próximos 7 dias e enviá-los via BLE criptografado à pulseira.
- **Localização Aproximada (`ACCESS_COARSE_LOCATION`):** Opcional, nunca usada para busca Bluetooth (`neverForLocation`) e nunca monitorada continuamente em segundo plano. Usada apenas se você ativar "Localização automática" no Clima para consultar a previsão no Open-Meteo.
- **Câmera (`CAMERA`):** Usada localmente apenas para ler QR Codes de pareamento do PC Bridge (`band9pc://`) ou importação de contas 2FA offline (`otpauth://`). Nenhuma imagem ou vídeo é gravado ou transmitido.
- **Não Perturbe (`ACCESS_NOTIFICATION_POLICY`):** Opcional; usada apenas para espelhar localmente o modo Não Perturbe entre celular e pulseira.

### 4. Uso das Permissões no Windows (PC Bridge)
- **Notificações do Windows (`userNotificationListener`):** Lê notificações em memória apenas dos apps escolhidos para enviá-las pela rede Wi-Fi local (autenticada por PIN) ao celular e à pulseira.
- **Microfone e Volume (Windows WASAPI):** Lê/alterna o mudo do microfone e controla o volume do Windows localmente. Nenhum áudio é gravado ou transmitido.
- **Rede Local (`privateNetworkClientServer`):** Escuta apenas na rede Wi-Fi privada (portas `8942/TCP` e `8943/UDP`) para comandos autenticados por PIN do seu celular pareado.

### 5. Armazenamento Local e Exclusão de Dados
- Preferências, projetos salvos no Watchface Studio, Auth Key da pulseira, PIN do PC Bridge e chaves 2FA TOTP ficam armazenados exclusivamente na pasta privada local do aplicativo (`allowBackup="false"` no Android). Dados sensíveis (MAC, Auth Key, PIN do PC, sementes 2FA e chaves de API de GIF) nunca entram no arquivo JSON de backup.
- **Exclusão de dados:** Como não existem servidores próprios, limpar os dados do app ou desinstalá-lo apaga permanentemente todas as informações locais do dispositivo.

### 6. Contato
Dúvidas sobre privacidade ou suporte:  
https://github.com/pimentelleo/band9-custom-watchfaces/issues
