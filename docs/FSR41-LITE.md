# NPU 1.5× 및 FSR 4.1 Lite 실험 · Snapdragon 8 Elite

[한국어](#한국어) · [English](#english)

## 한국어

### 0.62 · NPU로 무엇을 처리하나요?

**NPU 1.5×**는 게임이 그린 1280×720 화면을 1920×1080으로 확대합니다. 가로와 세로가 각각 1.5배, 전체 픽셀 수는 2.25배가 됩니다. 게임 로직과 3D 렌더링은 기존 CPU와 GPU가 계속 담당합니다. 프레임 수를 늘리려면 별도의 프레임 생성 설정이 필요합니다.

| 선택 | 처리 과정 | 확인할 HUD |
| --- | --- | --- |
| NPU 1.5× | GPU가 720p 입력을 준비하고 Qualcomm HTP가 고정 계수로 보간한 뒤 GPU가 1080p 화면을 표시 | `NPU 1.5×` 또는 `N15` |
| FSR 4.1 Lite | Vulkan 전후 처리와 Lite 모델 추론을 결합. 540p·720p·900p 지원 | `F4H`는 HTP 결과, `F4G`는 GPU 처리 |
| Snapdragon GSR 1 | GPU가 현재 프레임을 한 번에 확대. QNN 불필요 | `SGSR1` 또는 `G1` |
| GSR 2 공간 필터 | 원본 해상도에서 현재 화면을 처리. 이 앱에서는 프레임 크기 유지 | 화면 설정과 실행 로그에서 `gsr2=1` 또는 `GSR2: spatial-only` 확인 |

**처음 비교한다면** 자동 렌더러와 720p를 선택하고 프레임 생성을 끈 상태에서 GSR 1로 시작하세요. 이어서 **홈 → 화면 → Qualcomm QNN 받기**로 준비한 뒤 **NPU 1.5× → 적용**을 누르고 게임을 다시 시작하세요. 같은 장면에서 실제 필터와 화면 움직임을 확인한 후 2배 프레임 생성을 시험하세요. 시작할 때 3배·4배가 설정돼 있으면 NPU 경로가 열리지 않습니다. 배율을 내리고 게임을 다시 시작하세요.

### 기기 조건과 권한

이 앱은 [Qualcomm AI Engine Direct](https://www.qualcomm.com/developer/software/qualcomm-ai-engine-direct-sdk)의 QNN 런타임을 통해 Hexagon NPU의 HTP 백엔드에 작업을 전달합니다. 배포본은 **Android 13 이상, Snapdragon 8 Elite SM8750 계열, V79, Sync2, 호환되는 펌웨어**를 기준으로 준비했습니다. Snapdragon이라는 이름만으로는 지원 여부를 알 수 없습니다. [Mali 전용 R30](MALI.md)에서는 이 기능을 제공하지 않습니다.

앱에 별도 NPU 권한을 주거나 루팅하는 절차는 없습니다. 알림 권한은 게임 세션 알림을 표시할 때 사용합니다. QNN 설치가 끝나도 펌웨어의 FastRPC 통신, 그래프 초기화, 버퍼 연결과 추론이 성공해야 합니다. **QNN 설치 완료**는 준비 상태이고, **HUD의 N15**가 실제 결과 사용을 나타냅니다.

### 화면이 늦지 않도록 처리하는 방법

1. GPU는 현재 화면을 입력 버퍼에 기록합니다. 0.62의 직접 출력 경로에서는 출력 이미지를 준비하기 전에 이 명령과 준비 완료 신호를 먼저 기록합니다.
2. NPU 작업 스레드는 준비 신호를 확인한 뒤 계산합니다. 최근 입력이 일정하게 늦게 준비됐다면 초반 확인 간격을 넓힙니다. 준비 예상 시점에는 간격을 다시 좁힙니다.
3. 그동안 GPU는 직전 화면과 짝이 맞는 결과를 확인합니다. 첫 확인 때 없으면 다음 입력을 기록한 뒤 한 번 더 확인합니다. 늦은 프레임에는 GSR 1을 쓰고, 이미 사용한 화면을 반복하지 않습니다. 직전 결과를 사용하므로 한 프레임 정도의 추가 지연이 생길 수 있습니다.
4. `memory=shared`는 공유 버퍼, `memory=staged`는 복사가 필요한 경로입니다. `decode=fragment`는 표시할 때 버퍼를 바로 읽고 `decode=compute`는 중간 이미지를 사용합니다. 두 출력 경로 모두 NPU 결과를 표시할 수 있습니다.

### 0.62에서 Lite가 GSR 1으로 바뀔 때

720p 또는 900p 입력을 1080p로 직접 출력하면서 **NPU 사용 불가 시 절전**을 켜면 HTP 작업을 처음 준비하거나 결과가 제때 오지 않은 프레임에 GSR 1을 사용합니다. 이때 GPU에서 Lite 전체 계산을 반복하지 않습니다. 540p 입력, 간접 출력, 절전 옵션 해제 시에는 기존 처리를 유지합니다.

`PORT_LITE_TIMING`은 약 5초마다, 그리고 대기 진입 및 재시도 종료 시점에 기록됩니다. 결과가 계속 늦다면 아래 순서로 확인하세요.

1. `submitted`와 `consumed`는 누적값입니다. 재시도 후 제출 수와 사용 수가 함께 늘어야 실제로 HTP 결과가 화면에 반영된 것입니다. `missed`와 `skipped`는 같은 지연 작업에서 모두 늘 수 있어 두 값을 더해 작업 수로 계산하면 안 됩니다.
2. `gpu_pending`은 QNN 진입 전, `htp_pending`은 진입 후 결과 전달 전까지의 지연 건수입니다. GPU 대기에는 작업 스레드가 실행되기까지의 시간도 포함됩니다.
3. `jobs`는 해당 구간에 끝난 작업 수입니다. `release_us`와 `htp_us`는 그 작업들의 평균 입력 준비 시간과 평균 추론 시간입니다. 늦어서 버린 결과도 포함합니다. `jobs=0`일 때는 평균값을 비교하지 마세요.

### HTP, Lite GPU, SGSR1의 차이

`HTP`는 Qualcomm Hexagon Tensor Processor를 가리킵니다. Lite가 NPU에서 처리한 결과를 제때 받으면 HTP, GPU에서 처리한 결과를 쓰면 Lite GPU가 표시됩니다. 준비가 끝났어도 장면 부하나 입력 준비 시간에 따라 두 표시가 번갈아 나올 수 있습니다.

0.60까지는 NPU 결과를 120회 연속으로 제때 쓰지 못하면 해당 실행에서 계속 대체 경로를 사용했습니다. **0.61부터는 일시적인 지연이 풀리면 게임을 종료하지 않아도 NPU로 복귀할 수 있습니다.** NPU 1.5×도 같은 재시도 규칙을 사용합니다.

| 로그 | 앱에서 일어나는 일 |
| --- | --- |
| `PORT_SR cooldown` | NPU 작업을 잠시 쉽니다. 기본값은 GSR 1입니다. Lite의 절전 옵션을 끈 경우에는 Lite GPU를 사용합니다. |
| `PORT_SR retry` | 처음에는 3초 뒤, 처리할 수 있는 다음 화면에서 재시도합니다. 이전 화면 이력을 지우고 준비 프레임은 검사에서 뺍니다. |
| `PORT_SR recovered` | 최대 12회 검사 중 실제 결과를 3회 사용하면 정상 처리로 돌아갑니다. HUD에는 각 프레임에 실제 사용된 경로만 표시합니다. |
| `PORT_LITE_FALLBACK` | 그래프 초기화, 버퍼 연결 또는 실제 추론 오류입니다. 해당 실행 중에는 오류가 난 경로를 계속 재시도하지 않습니다. |

재시도에 실패하면 대기 시간을 6초, 12초, 24초, 최대 30초로 늘립니다. 다시 정상적으로 NPU 결과 60개를 사용하면 다음 대기는 3초로 돌아갑니다. 화면을 멈추고 계산이 끝나기를 기다리지 않습니다. **NPU 사용 불가 시 절전**을 끄면 Lite에서 대기 중 사용할 필터가 바뀝니다. NPU를 강제로 켜는 기능은 아닙니다.

### 전력을 비교하는 방법

- 같은 저장 지점에서 화면 밝기, 기기 주사율, FPS 제한, 해상도, 드라이버, 프레임 생성 배율을 고정하세요. 충전 케이블을 빼고 첫 로딩과 셰이더 준비가 끝난 다음 각 설정을 3분 이상 비교하세요. 게임 장면이 다르면 수치의 차이를 버전 탓으로 단정하기 어렵습니다.
- **설정 → 로그 내보내기**에서 `logs/hud-sensors.log`와 필요한 경우 `logs/hud-sensors.previous.log`를 확인하세요. 0.62은 게임 실행 중 약 10초 간격으로 HUD를 숨긴 상태에서도 기록합니다. `sessionMs`로 실행을 구분하고 `target`, `fgMode`, `fgRequested`가 같은 구간끼리 비교하세요. 요청한 배율과 실제 프레임 수는 다를 수 있습니다.
- `power`는 화면과 CPU 등을 포함한 **기기 전체의 배터리 소비전력 추정치**입니다. 충전 중이거나 센서가 값을 제공하지 않는 구간은 제외하세요. 순간값 하나보다 같은 길이 구간의 중앙값과 범위를 보세요. NPU 사용만으로 전력 감소가 보장되지는 않습니다.
- `PORT_LITE spatial`의 두 누적 카운터는 사용한 결과 수와 제출한 작업 수입니다. 같은 실행에서 구간 끝과 시작의 차이를 각각 구한 뒤 사용 수 증가분을 제출 수 증가분으로 나누면 그 구간의 사용 비율을 추정할 수 있습니다. 메뉴 전환과 첫 준비 프레임도 영향을 줍니다.

- 키시 V3 Pro는 `kishiUsb=1`일 때 USB 장치 목록에서 감지된 상태입니다. `0`은 미감지, `unknown`은 조회 불가입니다. 다른 패드나 다른 USB 식별자를 사용하는 모드는 구별할 수 없습니다. `kishiReports`는 앱 프로세스에서 게임 진동을 요청하고 응답을 받은 누적 횟수입니다. 진동 정지 신호와 설정 화면의 테스트는 제외됩니다. 같은 실행 내에서 증가량을 비교하세요. 이 수치로 진동 세기나 패드의 소비전력을 계산할 수는 없습니다.
- 키시 영향을 비교하려면 충전을 분리하고 같은 장면에서 패드 미연결, 연결, 다시 미연결 순으로 측정하세요. 같은 밝기와 음량을 유지하고 연결 직후에는 값이 안정될 때까지 기다리세요. 게임이 멈추거나 재개 화면이 뜬 구간은 제외하세요.

0.62는 공유 입력이 최근 세 번 모두 11ms 이상 걸린 경우에만 NPU 1.5×의 초반 확인 간격을 최대 3ms까지 늘립니다. `PORT_SR_TIMING`의 `polls`와 실제 사용 비율을 함께 비교하세요.

### NPU가 가끔 GSR 1로 바뀔 때

`PORT_SR decode=fragment`는 1080p 중간 이미지를 생략하는 경로입니다. `compute`는 기존 2단계 경로입니다. 두 경로 모두 NPU 결과를 사용할 수 있습니다. HUD에서 실제로 사용한 필터를 확인하세요.

플레이 중 약 5초마다 기록되는 `PORT_SR_TIMING`을 같은 장면과 같은 밝기, 프레임 제한, 프레임 생성 설정에서 비교하세요. 구간이 끝나기 전의 프레임은 다음 기록에 포함될 수 있습니다.

| 항목 | 의미 |
| --- | --- |
| `immediate` · `recovered` | 첫 확인 또는 두 번째 확인 때 유효한 직전 결과를 얻은 횟수 |
| `prime` · `reset` | 짝이 될 결과가 없는 프레임과 이력 초기화 횟수. 두 값은 겹칠 수 있습니다. |
| `gpu_pending` | 두 번째 확인까지 작업 스레드가 QNN 호출에 진입하지 못한 횟수. GPU 준비와 작업 대기 시간이 포함됩니다. |
| `htp_pending` · `busy` | QNN 호출에 진입했으나 결과를 받지 못한 횟수와 다음 쓰기 버퍼가 사용 중이던 횟수 |
| `release_us` · `htp_us` · `polls` | 작업 전달부터 GPU 준비를 확인하기까지의 평균 시간, QNN 실행 평균 시간(μs), 작업당 평균 준비 확인 횟수 |
| `mid` · `power_errors` | 추가 성능 요청이 수락된 횟수와 이 경로의 전력 설정 오류 수 |

0.62의 `slow`는 작업 전달 후 11ms 이내에 QNN에 진입했지만, 진입 후 3ms 이상 지나도 결과를 받지 못한 경우입니다. 공유 경로에서 이 조건이 150ms 안에 두 번 발생하면 최대 500ms의 중간 성능 단계를 요청할 수 있습니다. 추가 요청은 최소 10초 간격이며 평상시 자동 성능 조절은 따로 동작합니다. 복귀 요청 실패 시 작업 중 1초 이상 간격으로 재시도합니다. 초기 준비는 120회 연속 지연에 포함하지 않습니다.

### 0.59 · NPU 대신 SGSR1이 표시될 때

NPU 1.5×는 런처의 **홈 → 화면** 또는 게임 중 **사이드메뉴 → 그래픽 설정**에서 선택합니다. 저장 후 설정을 적용하고 게임을 다시 시작하세요. 먼저 프레임 생성을 끄고 시험하세요. NPU를 선택하면 720p로 맞춰지며, 다른 해상도를 선택하면 GSR 1로 전환됩니다.

| 전체 HUD | 축약 HUD | 의미 |
| --- | --- | --- |
| `NPU 1.5×` | `N15` | NPU에서 계산한 결과를 실제 화면에 사용 |
| `SGSR1` | `G1` | 해당 프레임은 GSR 1 사용. 초기 준비 중에도 표시될 수 있음 |
| `SGSR1 · RPC!` | `G1` | FastRPC 라이브러리를 불러오지 못해 초기화 실패 |
| `SGSR1 · NPU!` | `G1` | 그 밖의 NPU 준비 또는 처리 실패. 사이드메뉴의 설명과 로그에서 구분 |

**설정 → 로그 내보내기**로 받은 `logs/android-game.log`를 순서대로 확인하세요.

1. `PORT_SCALER requested=npu15`는 선택한 설정입니다. `PORT_OUTPUT scaler=fsr41`은 두 필터가 공유하는 초기 설정입니다.
2. `AOT: local ARM64 code ready` 뒤 `PORT_QNN scope=game rpc_order=system_first`가 있으면 게임 프로세스의 라이브러리 순서가 적용됐습니다. `unavailable`은 파일을 읽지 못한 경우, `probe_failed`는 해당 경로에서 셸 실행 검사에 실패한 경우입니다.
3. `PORT_QNN public_cdsprpc=loaded`와 `v79_stub=1`은 통신 라이브러리와 V79 모듈 로딩을 뜻합니다. 0.58에서 확인한 오류는 `public_cdsprpc=unavailable`, `v79_stub=0`, `PORT_SR failed qnn_dev_0x36b1` 순이었습니다.
4. `PORT_VIDEO 1280x720 1920x1080 npu15`가 나오는지 확인하세요. `sgsr1`만 나온다면 같은 실행의 ZIP을 보관하세요.

게임이 종료되면 `logs/last-game-exit.log`에 마지막 비정상 종료 직전 최대 64줄과 ARM64 실행 준비 중 발생한 링커 오류가 남습니다.

### 0.57 · NPU 1.5× 공간 필터

**홈 → 화면 → Qualcomm QNN 받기**로 준비한 뒤 **NPU 1.5×**를 선택하고 **적용**을 누르세요. 이미 준비된 QNN은 다시 받지 않아도 됩니다. 내부 해상도는 720p로 설정됩니다. 렌더러 자동, 프레임 생성 끄기 또는 2배로 게임을 다시 시작하세요. Android 13 이상, Snapdragon 8 Elite(SM8750)와 지원되는 Vulkan 드라이버가 필요합니다.

게임 전용 모델 가중치를 쓰지 않는 고정 계수 필터입니다. Vulkan이 입력을 8비트로 준비하고, HTP에서 6×6 합성곱 한 번으로 입력 2×2 간격마다 출력 3×3 픽셀을 계산합니다. Vulkan이 결과를 1080p로 펼치고 가장자리 3픽셀을 보정합니다. 직전 프레임의 계산 결과를 사용하므로 한 프레임 지연될 수 있습니다. 드라이버에 따라 버퍼 복사 비용이 달라집니다.

| 관찰한 표시 | 의미 |
| --- | --- |
| `PORT_QNN probe=port_sr_720_v1 … slots=2 rc=0x0` | 두 버퍼에서 준비용 연산 성공 |
| `PORT_SR ready` | GPU와 HTP가 사용할 버퍼 준비 완료 |
| `PORT_VIDEO 1280x720 1920x1080 npu15` · HUD `N15` | 실제 프레임에 NPU 결과를 사용 |
| `PORT_LITE spatial` | HTP 처리 시간(µs), GPU 시간 자리(0), 결과 사용 횟수, 작업 제출 횟수 |
| `G1` | 준비 중이거나 결과가 늦거나 사용할 수 없어 GSR 1 처리 |

연속 지연이면 GSR 1을 사용하다 다시 시험하고, 초기화나 처리 오류가 확인되면 그 실행에서는 GSR 1을 유지합니다. NPU 1.5×는 Lite GPU로 전환하지 않습니다. 전력과 화질은 같은 장면에서 비교하세요.

### FSR 4.1 Lite

0.53부터 FSR 4.1 Lite 모델 가중치와 셰이더, 연산 그래프가 포함되어 있습니다. Asterwake APK는 필요 없습니다. Lite는 기본으로 꺼져 있으며, ZeroFG나 LSFG만 사용할 때는 Qualcomm QNN을 받지 않아도 됩니다.

[Asterwake](https://github.com/Link-248/asterwake/blob/d9d6cf756fc3d62716ab88863042a1b804214421/android/NPU.md)의 FSR 4.1.2 Lite 코드를 Android Bionic 렌더러에 연결합니다. 게임이 마지막으로 그린 SDR 화면을 사용해 Vulkan에서 입력 변환과 전후 처리를 하고, Qualcomm QNN의 HTP 백엔드로 추론을 요청합니다. 게임의 실제 깊이와 모션 벡터는 전달하지 않습니다. 빠른 이동 중에는 한 프레임의 지연이나 잔상이 생길 수 있습니다.

### Qualcomm QNN 2.52.0

| 파일 | 출처 | SHA-256 |
| --- | --- | --- |
| [qnn-runtime-2.52.0.aar](https://repo.maven.apache.org/maven2/com/qualcomm/qti/qnn-runtime/2.52.0/qnn-runtime-2.52.0.aar) | Qualcomm QNN · Maven Central | `02fb79bc70368e86a27c4d26f54cb030f51575f18ee1cc9bd5f2fdf195b30f6c` |

1. **홈 → 화면 → Qualcomm QNN 받기**를 누르세요. 이 창을 열어 두면 앱이 Maven Central에서 QNN을 내려받고 검증합니다. 이전에 설치를 마쳤다면 바로 3단계로 넘어가세요.
2. 오프라인에서는 위 파일을 저장한 뒤 **QNN 파일 가져오기 (.aar)**로 선택하세요. 앱은 정확한 버전과 해시를 확인한 뒤 필요한 라이브러리와 고지문만 앱 전용 저장소에 설치합니다.
3. **패치 → 패치 확인**을 실행하고 540p, 720p 또는 900p를 선택하세요. 렌더러를 **자동**으로 설정하고 **화면 → FSR 4.1 Lite**를 선택하고 **적용**을 누른 뒤 게임을 다시 시작하세요.
4. 먼저 프레임 생성을 끄고 HUD에서 `HTP`, `G1` 또는 `Lite GPU` 중 어떤 표시가 나오는지 확인하세요. 이후 **ZeroFG 또는 LSFG 2배**와 함께 사용할 수 있습니다. 3배·4배에서는 Lite가 중단됩니다. 3배·4배로 게임을 시작했다면 끄기 또는 2배로 변경하고 게임을 다시 시작하세요.

0.52부터 `QTI SM8750P`와 `TB322FC_CN_OPEN_USER_…` 같은 표기도 인식합니다. **홈 → 화면**에 지원 조건이 표시됩니다. QNN 받기 버튼이 없으면 감지된 칩셋과 모델명을 확인하세요. 프레임 생성과 함께 쓸 때 간략 표기 `F4H`는 실제 사용한 HTP 결과, `F4G`는 Lite GPU 처리, `G1`은 GSR 1 처리, `F4…`는 준비 중, `F4–`는 비활성 상태를 뜻합니다.

### 동작 조건

- Android 13 이상, ARM64 Bionic, SM8750 기기(일부 Lenovo 펌웨어는 TB322FC 모델명 또는 elden 기기명으로 인식), V79 런타임과 호환되는 펌웨어가 필요합니다. 목표 기기는 Lenovo Legion Y700 Gen 4입니다. 기종 표기만으로 동작을 보장할 수 없습니다.
- Sync2, FP16, 정수 내적, 컴퓨트 서브그룹 쿼드 연산과 형식 지정 없는 스토리지 이미지 쓰기가 필요합니다. 기존 렌더러, HDR, GSR 2 중복 적용과 맞지 않는 입력 크기는 제외됩니다.
- 한국판 CUSA01741과 지원되는 해외판 모두 실제로 확인된 해상도 패치와 렌더러 입력 크기가 맞아야 합니다. Lite 설정은 게임 실행 파일과 ARM64 AOT 패치 내용을 바꾸지 않습니다.

| 게임 입력 | 출력 | 사용 그래프 |
| --- | --- | --- |
| 960×540 | 1280×720 | 720p |
| 1280×720 | 1920×1080 | 1080p |
| 1600×900 | 1920×1080 | 1080p |

### 실기에서 확인할 항목

1. 먼저 540p에서 같은 드라이버, 화면 주사율, 60 FPS 제한을 유지하고 SGSR 1과 Lite를 비교합니다. 첫 실행의 그래프 준비가 끝난 뒤 같은 구간에서 각각 FPS, 프레임 시간, 전력, 움직임과 글자 선명도를 확인합니다.
2. HUD의 **Lite …**는 준비 중, **Lite GPU**는 GPU 처리, **Lite HTP** 또는 **HTP … ms**는 완료된 HTP 출력을 실제로 사용한 표본입니다. 시간은 추론에 걸린 시간입니다. GPU 사용률이나 전체 프레임 시간이 아닙니다. HUD는 최근 표본을 짧게 유지합니다.
3. 내보낸 로그에서 `PORT_RENDERER active=sync2`, `PORT_OUTPUT`, `PORT_VIDEO`, `PORT_LITE`를 확인합니다. `PORT_LITE` 뒤에는 상태, HTP와 GPU 시간(µs), 적용한 HTP 결과 수, 전체 처리 횟수, 사유가 붙습니다. `submitted`만 증가하고 `consumed`가 0이면 화면에 HTP 결과가 반영되지 않은 것입니다.
4. 720p와 900p에서도 같은 비교를 반복합니다. 화면 전환, 백그라운드 복귀, 설정 해제 후 재시작도 확인합니다. 실기에서 처리 시간과 화질을 확인하기 전에는 성능 개선 수치를 제시할 수 없습니다.

초기화 중에는 원래 화면을 표시합니다. NPU 초기화에 실패하거나 결과가 120회 연속 늦으면 기본적으로 GSR 1을 사용합니다. 0.61부터는 연속 지연일 때 자동으로 재시도합니다. **NPU 사용 불가 시 절전**을 끄면 0.54와 같은 Lite GPU 처리를 선택할 수 있습니다. 이 경우 프레임 시간과 전력 소모가 늘 수 있습니다. 초기 설정에는 검증된 QNN 파일이 필요합니다.

`PORT_OUTPUT`은 요청한 설정입니다. `PORT_VIDEO`의 마지막 항목이 `fsr41`일 때 실제로 Lite 출력이 쓰입니다. `PORT_QNN`에서 V79 라이브러리와 장치 초기화 상태를 확인하고, `PORT_LITE_FALLBACK`에서 전환 사유를 확인하세요. Lite GPU로 전환한 뒤 `PORT_LITE gpu`와 처리 횟수 증가를 함께 확인하세요. `PORT_LITE off` 또는 `error`는 처리된 결과를 쓰지 못했다는 뜻입니다.

### 화면이 멈췄을 때

**설정 → 로그 내보내기**를 사용하세요. `presentation-events.log`에서 `unchanged-frames`와 `frames-resumed`를 찾아 일시정지·재개 시점과 비교하세요. `android-game.log`의 `Stall:`, `Readback source`, `Wait profile:`에서 GPU 작업 하나를 오래 기다린 기록이 있는지 확인하세요. `PORT_READBACK_SLOW`는 긴 GPU 대기를, `PORT_READBACK_REUSE`는 중복 읽기 처리 횟수를 보여 줍니다.

## English

### 0.62 · Picking a filter and checking power

NPU 1.5× scales a 1280×720 image to 1920×1080. Width and height each increase by 1.5×, giving 2.25× as many pixels. The CPU and GPU still run the game. A separate frame generator can increase output cadence.

| Option | Processing | What to check |
| --- | --- | --- |
| NPU 1.5× | Fixed filter on Qualcomm HTP, with GPU input preparation and display | `N15` means a paired result was used |
| FSR 4.1 Lite | Lite graph with Vulkan pre- and post-processing | `F4H` for HTP, `F4G` for GPU |
| GSR 1 | Single-pass GPU scaling, no QNN required | `G1` or `SGSR1` |
| GSR 2 | Current-frame spatial filtering at the input resolution | Check the selected filter and launch log |

Start with Auto, 720p and frame generation off. Compare GSR 1 with NPU 1.5× from the same save. Use Android 13+, SM8750/V79, compatible firmware and Sync2. There is no separate NPU permission step. Installing QNN only prepares the libraries. FastRPC, graph setup, buffer sharing and inference must succeed. NPU 1.5× can add a frame of latency and falls back to GSR 1 for a late frame. At launch, use up to 2× frame generation. Restart after changing 3× or 4× back to 2× or off.

For power comparisons, unplug the device and keep brightness, refresh rate, frame cap, resolution and frame generation fixed. After warmup, compare several minutes of the same scene. In **Settings → Export logs**, check `logs/hud-sensors.log` and the previous file if present. During active play, 0.62 records battery estimates about every 10 seconds even with the HUD hidden. Group by `sessionMs`, `target`, `fgMode` and `fgRequested`. Compare the median and spread of valid whole-device readings. The last two counters in `PORT_LITE spatial` track results used and jobs submitted. Use differences within the same run.

### Diagnosing Lite retries in 0.62

With **Save power if NPU is unavailable** enabled, the 1080p direct path uses GSR 1 on priming and late frames, including retries. The renderer can skip the full Lite GPU chain and keep valid pending work. The 540p input, indirect output and power-saving opt-out retain their previous fallback.

Check `PORT_LITE_TIMING` every five seconds of active processing and at cooldown or probe completion. Both cumulative `submitted` and `consumed` should grow when HTP output is being used. One late job can affect both `skipped` and `missed`. For each interval, `gpu_pending` counts delays before QNN entry, including scheduling, and `htp_pending` counts delays after entry. `release_us` and `htp_us` average input handoff and inference across `jobs` successful completions, including discarded results. Ignore these averages when `jobs=0`.

### HTP, Lite GPU and SGSR1

HTP stands for Hexagon Tensor Processor. The HUD reports the processor whose result was used for that frame. In 0.62, after 120 consecutive misses both Lite and NPU 1.5× pause new NPU work. With the default power-saving option the renderer uses GSR 1 during the pause. Disabling it allows Lite GPU on the Lite path.

After 3 seconds the next eligible frame starts a probe with fresh history. Three consumed results within 12 eligible checks restore normal operation. Failed probes back off for 6, 12, 24 and then 30 seconds. After 60 more successful results the delay returns to 3 seconds. Look for `PORT_SR cooldown`, `PORT_SR retry` and `PORT_SR recovered`. Setup, binding and inference errors remain terminal for the session and report `PORT_LITE_FALLBACK`.

In the battery log, `kishiUsb` is 1 if the Kishi V3 Pro USB identifier is visible, 0 if absent and unknown if unavailable. Other models and IDs are outside this check. `kishiReports` counts acknowledged nonzero game haptic reports in this process. Compare changes within one session. The count does not measure strength or watts. Try disconnected, connected, then disconnected again in the same scene. Keep audio and brightness fixed and exclude pauses.

In 0.62 the NPU 1.5× worker can sleep up to 3 ms early in a wait when all three recent shared handoffs took at least 11 ms. Compare `polls` in `PORT_SR_TIMING` alongside the share of results used.

### Intermittent GSR 1 frames

`PORT_SR decode=fragment` reads the NPU buffer in the final draw. `compute` uses the original two passes. Both paths can show NPU frames. In `PORT_SR_TIMING`, `immediate` and `recovered` count paired results ready at the first and second checks. `prime` and `reset` may overlap. `gpu_pending` includes queue delays before the worker enters QNN. `htp_pending` means the worker entered QNN but had yet to publish the result. `busy` means a write slot was still in use. `release_us` includes scheduling, and `htp_us` reports average inference time. `polls` is the average number of readiness checks per job.

In 0.62, `slow` counts pending results that entered QNN within 11 ms of dispatch and were still pending after at least 3 ms in that path. Two such delays within 150 ms on shared memory can request a 500 ms mid-level window at most once every 10 seconds. `mid` counts accepted requests and `power_errors` records setting failures. Failed restores can retry once per second during work. Normal load-based control remains active. Priming clears the miss streak.

### 0.59 · When the HUD says SGSR1

Select NPU 1.5× from **Home → Video** or **In-game menu → Graphics settings**, apply and restart with frame generation off. This selects Auto and 720p. Changing to another resolution switches to GSR 1.

In the full HUD, `SGSR1` means GSR 1 drew the frame. `RPC!` indicates a FastRPC loading failure and `NPU!` flags another NPU initialization or processing issue. Check the side menu for the reason. The compact HUD shows `G1` for GSR 1 and `N15` for an actual NPU result.

In `logs/android-game.log`, look for `PORT_SCALER requested=npu15`, then `PORT_QNN scope=game rpc_order=system_first` after the last cache check. `unavailable` means the vendor library was unreadable. `probe_failed` means the startup check failed. `PORT_QNN public_cdsprpc=loaded` and `v79_stub=1` indicate loaded libraries. Confirm actual output with `PORT_VIDEO` below. If the game exits unexpectedly, export logs from Settings and include `logs/last-game-exit.log`.

### 0.57 · NPU 1.5× spatial filter

Choose **Home → Video → Download Qualcomm QNN** once, then **NPU 1.5× → Apply** and restart. This selects 720p internally. Use Auto with frame generation off or 2× on Snapdragon 8 Elite, Android 13 or later and a compatible Vulkan driver.

Vulkan packs the image for a fixed Catmull–Rom convolution on HTP. Each stride of two produces a 3×3 output tile. Vulkan unpacks the 1080p result and clamps the outer three pixels using the paired input. This mode uses no trained model. It can add a frame of latency.

`PORT_QNN probe` tests both buffer slots. A frame that consumes the result reports `PORT_VIDEO 1280x720 1920x1080 npu15` and HUD `N15`. `PORT_LITE spatial` reports HTP microseconds, a reserved zero, consumed results and submitted jobs. The renderer uses GSR 1 (`G1`) for late results and stays on GSR 1 after a terminal error. Repeated lateness triggers a temporary pause. Device performance and power use remain unverified.

### FSR 4.1 Lite

Since 0.53 the app includes the FSR 4.1.2 Lite weights, shaders and both quantised graph packs. Register the verified Qualcomm QNN runtime before selecting Lite. Completed setups carry over.

1. On a supported Android 13+ SM8750/V79 device, choose **Home → Video → Download Qualcomm QNN**. Leave this panel open until verification finishes. Alternatively use **Import QNN file (.aar)** with the [exact runtime above](#qualcomm-qnn-2520). No Asterwake APK is required.
2. Check patch compatibility in **Mods & cheats**. Set the renderer to **Auto**, choose 540p (720p output), 720p or 900p (1080p output) and select **FSR 4.1 Lite** under **Video**. Press **Apply** and restart the game.
3. Test first with frame generation off. Both ZeroFG and LSFG can run at 2× with Lite. 3× and 4× suspend Lite. If you started at 3× or 4×, restart at 2× or Off.

Version 0.52 also recognises `QTI SM8750P` and build IDs such as `TB322FC_CN_OPEN_USER_…`. Video shows the detected model on unsupported devices. The Lenovo Y700 Gen 4 can also be identified by TB322FC or elden. In the compact HUD, `F4H` marks a consumed HTP result, `F4G` GPU processing, `F4…` preparation and `F4–` inactivity.

Lite needs Sync2 and a matching SDR input. NPU processing also needs compatible DSP firmware. The integration uses the final colour buffer only and may add a frame of latency. The HUD reports HTP time after consuming a completed inference result. **Lite GPU** indicates GPU processing. With 0.62, a setup error switches the current session to GSR 1 (`G1`) by default, while a missed deadline streak allows a later retry. Turn off **Save power if NPU is unavailable** to keep the 0.54 Lite GPU fallback, which can increase power use. The unscaled source remains available when no valid Lite result is ready. Check `PORT_QNN` for device setup, `PORT_LITE_FALLBACK` for the reason, and `PORT_LITE gpu` with increasing dispatch counts for GPU work. Compare the same scene with SGSR 1 after warm-up. Check the `PORT_LITE` counters as well as frame time and battery power.

### Checking a pause or a stalled frame

After a stall, use **Settings → Export logs**. In `presentation-events.log`, compare `unchanged-frames` and `frames-resumed` with any pause and resume events. In `android-game.log`, check `Stall:`, `Readback source` and `Wait profile:` for a long wait on a single GPU operation. Use `PORT_VIDEO` and the `PORT_LITE` counters to check actual scaling. A request in `PORT_OUTPUT` alone cannot confirm it. Look for `PORT_READBACK_SLOW` and `PORT_READBACK_REUSE` to review GPU waits and readback reuse.

### Build and provenance

- The [build workflow](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/.github/workflows/lsfg4-arm64.yml) documents the complete commands. The release includes the adapter, 12 shaders, weights, two graph packs, the verified 720p layout changes and the [required notices and sources](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/docs/FSR41-CREDITS.md). QNN remains external. The pinned Asterwake release is only a build input.
- Set `GOW3_BUILD_LITE=1` for both the renderer and packaging stages. Set `GOW3_LITE_SOURCE` to the pinned Asterwake checkout. [prepare_lite_sources.py](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/tools/android/bionic/prepare_lite_sources.py) reads Git objects at `d9d6cf756fc3d62716ab88863042a1b804214421` and removes the bounded 12 ms result wait while retaining slot validation. See the [GPL source and license](https://github.com/Link-248/asterwake/tree/d9d6cf756fc3d62716ab88863042a1b804214421/dm/gfx/vk_android/fsr4npu).
- [stage_lite.py](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/tools/android/bionic/stage_lite.py) verifies the model archive and Qualcomm QNN 2.52.0 AAR before selecting the allowed files. The pinned generator creates the matching 720p shaders and graphs. Both tiers and the V79 stub and skeleton must pass verification. The project uses direct in-process QNN. It does not install a companion, provision DSP access or change device permissions.
- Use only inputs you are permitted to use. Review the [upstream notices](https://github.com/Link-248/asterwake/blob/d9d6cf756fc3d62716ab88863042a1b804214421/android/NOTICE.md) and Qualcomm terms separately. Keep generated asset data, archives, device caches, game content and signing material out of Git.
