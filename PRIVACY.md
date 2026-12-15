# Privacy Policy — Band 9 Companion & Band 9 PC Bridge

**Last updated:** December 15, 2026  
**Publisher:** Leonardo Araujo Pimentel  
**Repository:** https://github.com/pimentelleo/band9-custom-watchfaces

---

## English

**Band 9 PC Bridge** (Windows MSIX) and **Band 9 Companion** (Android) are 100% local-first, open-source (GPL-3.0) utilities designed to connect a user's Windows PC and Android smartphone with their Xiaomi Smart Band 9 Active over their own private local Wi-Fi network (LAN) and Bluetooth Low Energy (BLE).

### Data We Collect
- **None.** Neither Band 9 PC Bridge nor Band 9 Companion collects, stores, sells, or transmits any personal data, analytics, crash telemetry, or advertising identifiers to the publisher or to any third-party server.

### How Permissions and Local Data Are Used
- **Windows Notifications (`userNotificationListener`):** When explicitly granted by the user in Windows Settings and filtered by the user's selected application checklist, Band 9 PC Bridge reads notification titles, message text, and dismissal events locally in memory solely to forward them over the user's local Wi-Fi LAN (authenticated with a locally generated random PIN) to the user's own Android phone and Band 9 Active. Notification content is never written to disk by the app and never leaves the user's local network.
- **Audio & Microphone Control (Windows WASAPI):** Used locally to read active capture session status (e.g., active call mute state) and adjust Windows master output volume when requested by the user's band. No audio is ever recorded, captured, or transmitted.
- **Local Network (`privateNetworkClientServer`):** Used exclusively to listen on a local LAN port (default `8942/TCP` and `8943/UDP`) for PIN-authenticated requests from the user's paired Android phone on the same private network.
- **Local Configuration:** Only the local port, random pairing PIN, and the user's selected notification app list are saved locally inside the app's private Windows package data folder. Uninstalling the app removes all local configuration data.

### Contact
For privacy questions or support, open an issue at:  
https://github.com/pimentelleo/band9-custom-watchfaces/issues

---

## Português (Brasil)

O **Band 9 PC Bridge** (Windows MSIX) e o **Band 9 Companion** (Android) são aplicativos open-source (GPL-3.0) 100% locais criados para conectar o PC Windows e o celular Android do usuário à sua Xiaomi Smart Band 9 Active exclusivamente na rede Wi-Fi local (LAN) e via Bluetooth Low Energy (BLE).

### Dados Coletados
- **Nenhum.** Nem o Band 9 PC Bridge nem o Band 9 Companion coletam, armazenam em nuvem, vendem ou transmitem dados pessoais, telemetria, métricas de uso ou identificadores de publicidade para o desenvolvedor ou terceiros.

### Como as Permissões e os Dados Locais São Utilizados
- **Notificações do Windows (`userNotificationListener`):** Somente após autorização explícita do usuário no Windows e apenas para os aplicativos marcados na lista escolhida pelo usuário, o Band 9 PC Bridge lê título, texto e eventos de remoção das notificações em memória para encaminhá-los pela rede Wi-Fi local (autenticada por PIN aleatório) ao celular e à Band 9 Active do próprio usuário. O conteúdo das notificações nunca é salvo em disco pelo aplicativo e nunca sai da rede local.
- **Controle de Microfone e Volume (Windows WASAPI):** Utilizado localmente apenas para consultar/alternar o estado de mudo do microfone ativo e ajustar o volume principal do Windows quando acionado na pulseira. Nenhum áudio é gravado, capturado ou transmitido.
- **Rede Local (`privateNetworkClientServer`):** Utilizada exclusivamente para comunicação local autenticada por PIN entre o PC e o celular do próprio usuário na mesma rede Wi-Fi privada.
- **Configuração Local:** Apenas porta local, PIN aleatório de pareamento e a lista de aplicativos escolhidos para notificação são salvos localmente na pasta privada do pacote MSIX. Ao desinstalar o aplicativo, esses dados são removidos automaticamente.

### Contato
Dúvidas sobre privacidade ou suporte:  
https://github.com/pimentelleo/band9-custom-watchfaces/issues
