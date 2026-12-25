# Daedalus 3.0.0 · HID + USB XInput · 한국어

이 브랜치는 Android ARM64 Bionic용입니다. [Daedalus v3.0.0 릴리스](https://github.com/erickmendes22/gow3_android_daedalus_fork/releases/tag/v3.0.0-daedalus-bionic)의 런타임과 드라이버를 검증하고 패드 입력과 진동을 담당하는 실행 파일을 다시 빌드합니다. 게임 파일은 제공하지 않습니다.

## 설치 및 실행

- GitHub Actions의 **Daedalus 3.0.0 ARM64 gamepad build**에서 이 브랜치의 성공한 실행을 선택합니다. 압축 파일에는 서명된 APK와 SHA-256 검사값이 들어 있습니다.
- 패키지 ID는 `com.gow3.android.bionic.ub2.rumble.usb`입니다. 기존 Daedalus와 Rumble 앱을 유지할 수 있습니다. 테스트 빌드마다 서명 키가 달라집니다. 이전 앱을 삭제하기 전에 세이브를 꼭 내보내세요.
- 한국판은 `eboot.bin`이 있는 `CUSA01741` 폴더를 선택하세요. 업데이트 폴더는 별도로 선택합니다. 앱 언어는 **Settings → Language → 한국어**에서 바꿀 수 있습니다. 게임 자체의 언어 파일은 바뀌지 않습니다.
- 첫 컴파일을 마친 후 **설정 → 게임 바로 실행**을 켜면 앱 아이콘에서 런처 화면을 건너뜁니다. 게임 중에는 왼쪽 가장자리 메뉴에서 **런처로 돌아가기**를 선택하세요.

## 외장 패드 진동

| 모드 | 사용 방법 |
| --- | --- |
| 키시 V3 Pro HID | Nexus 버튼을 누른 채 A를 누릅니다. USB XInput 옵션은 꺼도 됩니다. |
| 유선 USB XInput (실험 기능) | Nexus 버튼을 누른 채 X를 누르고 앱의 **설정 → USB XInput**을 켭니다. 표준 Xbox 360 또는 GIP USB 인터페이스를 한 대만 연결합니다. |
| Android 표준 게임패드 | Android가 입력 기기에 제공하는 진동 모터를 사용합니다. 태블릿 본체는 진동하지 않습니다. |

**게임패드 진동 테스트**를 누르세요. USB 권한을 허용한 뒤에는 한 번 더 눌러주세요. USB XInput은 게임과 테스트 중에만 해당 USB 인터페이스로 버튼, 스틱, 트리거, 진동을 함께 처리합니다. 다른 앱이 패드를 사용 중이면 종료하고 패드를 다시 연결하세요. 전송 성공 메시지만으로 실제 진동을 확인할 수는 없습니다.

## 성능과 진단

- HUD에서 GPU 뒤의 %는 드라이버 사용률입니다. **여유**는 Android가 제공하는 가용 용량 추정치이고 **MHz**는 읽은 클럭입니다. 측정할 수 없으면 그 상태를 표시합니다.
- 게임 중 23 오류가 나면 **설정 → 로그 내보내기**에서 ZIP을 저장하세요. `logs/last-exit-23.log`에 종료 기록과 직전 로그를 보관합니다. 원인을 확인할 때는 게임 파일 대신 해당 로그의 `STOP:` 줄과 당시 상황을 공유하세요.
- Kishi HID 참고 자료는 [rumblebridge](https://github.com/Mokomis/rumblebridge), 모드 단축키는 [Razer 한국어 안내서](https://dl.razerzone.com/master-guides/KishiV3Pro/RazerKishiV3Pro-kr.pdf)에 있습니다.

---

## 원본 프로젝트 문서

# God of War III — Daedalus Fork · Bionic

**Versão: 2.1.6-daedalus.4-bionic**

**Português (Brasil)** | [English](README.en.md)

Fork mantido por **erickmendes22 — [Daedalus Emulator](https://www.youtube.com/@daedalusemulator)**, baseado no [projeto Android de zFitness](https://github.com/zFitness/gow3_android) e no trabalho dos colaboradores dos projetos de origem.

## Runtime nativo Android/Bionic

Esta versão utiliza **Bionic, a biblioteca de sistema nativa do Android**, com apresentação gráfica por **AHardwareBuffer** e integração Vulkan para drivers do sistema ou personalizados.

O código original do jogo continua sendo traduzido de **x86-64 para ARM64 pelo FEXCore**, enquanto o renderizador baseado no shadPS4 traduz os gráficos para Vulkan.

O projeto é dedicado a **God of War III Remastered**.

## Principais recursos

- **Seleção de drivers:** driver do sistema, Turnip integrado ou driver personalizado.
- **Resoluções de renderização selecionáveis**, incluindo 720p, 900p e 1080p.
- **Melhorias de desempenho e sincronização gráfica**, com otimizações de shaders, cache e transferências de dados.
- **Correções de coerência do cache de texturas** no renderizador.
- **Patches opcionais** para efeitos gráficos, sombras, vídeos e correção de texturas corrompidas.
- **Instalação direta de PKG**, incluindo atualizações para o jogo selecionado.
- **Contador de FPS configurável:** visibilidade, posição e tamanho.
- **Interface em inglês e português brasileiro**, incluindo as configurações durante o jogo.
- **Seleção de português no jogo** conforme a edição e os idiomas disponíveis nos arquivos instalados.
- **Gerenciamento de saves e exportação de logs.**

A versão atual utiliza **renderização direta, sem FSR e sem LSFG**.

## Requisitos

- **Android 11 ou superior.**
- Dispositivo **ARM64 — arm64-v8a**, sem necessidade de root.
- GPU e driver compatíveis com os recursos Vulkan exigidos pelo runtime.
- Sua própria cópia de **God of War III Remastered**.

Os patches dependem da edição e da versão do executável. Os patches disponíveis no catálogo são voltados à atualização **01.02**.

## Instalação

1. Baixe e instale o APK em [Releases](https://github.com/erickmendes22/gow3_android_daedalus_fork/releases).
2. Conceda a permissão de acesso aos arquivos solicitada na primeira abertura.
3. Selecione uma pasta com o jogo já extraído ou utilize **Instalar PKG**.
4. Configure a resolução, os patches e o driver desejados.
5. Inicie o jogo.

O desempenho varia conforme o aparelho, o driver, a resolução e os efeitos selecionados.

## Créditos

- **erickmendes22 / Daedalus Emulator** — manutenção desta fork e adaptações para Android.
- **[zFitness/gow3_android](https://github.com/zFitness/gow3_android)** — projeto Android usado como base.
- **[ducvd89/Bloodborne-Android](https://github.com/ducvd89/Bloodborne-Android)** — infraestrutura Android/Bionic adaptada para o carregamento de drivers Vulkan, apresentação por AHardwareBuffer, preparação nativa e compilação de dependências.
- **[FelipePrado0/gow3_pc](https://github.com/FelipePrado0/gow3_pc)** e **[R-V-L/gow3_pc](https://github.com/R-V-L/gow3_pc)** — projetos de origem e melhorias do port.
- **[deadinside28/bloodborne_pc](https://github.com/deadinside28/bloodborne_pc)** — projeto que fundamentou a cadeia de ports.
- **[cuesta4/shadPS4](https://github.com/cuesta4/shadPS4)** e **[equipe do shadPS4](https://github.com/shadps4-emu/shadPS4)** — renderizador e correções gráficas.
- **[FEX-Emu](https://github.com/FEX-Emu/FEX)** — tradução dinâmica do código x86-64 para ARM64.
- **[fexdroid](https://github.com/cobrabm12/fexdroid)** — infraestrutura Android utilizada pelo projeto de origem.
- **kvicken, cuesta4 e illusion0001** — patches e trabalhos que deram origem às adaptações de resolução, texturas, vídeos e taxa de quadros.
- **StevenMXZ, WinNative-Emu e colaboradores do Mesa/Turnip** — drivers integrados e respectivas correções.

Mais atribuições estão nos [avisos do runtime Bionic](tools/android/bionic/NOTICE.txt) e nas licenças dos componentes utilizados.

## Suporte

**YouTube:** [@daedalusemulator](https://www.youtube.com/@daedalusemulator)  
**Problemas e sugestões:** [GitHub Issues](https://github.com/erickmendes22/gow3_android_daedalus_fork/issues)

Ao relatar um problema, informe o aparelho, o driver, a versão do jogo e anexe os logs exportados pelo aplicativo.

## Licença

**GNU GPL v2 ou posterior.** Consulte [LICENSE](LICENSE). Os componentes de terceiros mantêm suas respectivas licenças.

Nenhum arquivo do jogo é distribuído. Este projeto não é afiliado à Sony Interactive Entertainment ou ao Santa Monica Studio.
