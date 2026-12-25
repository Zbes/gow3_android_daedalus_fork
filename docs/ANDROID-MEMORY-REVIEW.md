# Android 메모리 재매핑 검토 · 0.29

0.29의 배포용 ARM64 실행기는 기존 버전을 유지합니다. 이 문서는 [Android 소스](../src/runtime_memory.c)와 SpartanPort의 차이, 그리고 별도 호스트 테스트 결과를 기록합니다. 특정 게임 장면의 원인은 확인되지 않았습니다.

## 검토 결과

| 항목 | Android에서 확인한 동작 | 적용 판단 |
| --- | --- | --- |
| [유연 메모리 분할](https://github.com/FelipePrado0/SpartanPort/commit/ed3af5b7dd66aae5e5f0ed3020c3a53979f0b97d) | `split_at`이 직접 메모리에서만 오른쪽 영역의 물리 오프셋을 이동합니다. 유연 메모리에서 가운데 페이지를 해제하면 첫 페이지를 반환할 수 있습니다. | 예약 영역만 제외하도록 바꾼 비교 테스트에서 해제 위치와 남은 영역의 오프셋을 확인했습니다. |
| [고정 주소 덮어쓰기](https://github.com/FelipePrado0/SpartanPort/commit/e650a33d7529e270d6d7bf44405eaa628de87eb8) | `place`가 겹치는 이전 영역을 교체하면서 새 GPU 매핑만 알립니다. 이전 버퍼나 이미지가 남을 가능성이 있습니다. | 직접·유연·일괄 매핑에서 덮어쓰기 가능 여부를 먼저 확인하고 기존 GPU 참조를 안전하게 해제해야 합니다. 현재 대기열은 64개로 제한됩니다. |
| [메모리 잠금과 GPU 작업 순서](https://github.com/FelipePrado0/SpartanPort/commit/21db7f29512e606bdc40c4475671a00bbea69977) | Android는 영역 테이블의 쓰기 잠금을 풀고 나서 GPU 콜백을 실행합니다. | 쓰기 잠금 중 GPU에 동기 호출하면 재진입 시 멈출 수 있습니다. 이미 교체한 뒤에 콜백을 보내면 새 데이터가 이전 데이터와 섞일 수 있습니다. 실행기와 GPU 경로를 함께 검증해야 합니다. |

## 재현 방법과 범위

[테스트 코드](https://github.com/Zbes/gow3_android_daedalus_fork/blob/aa55d0bbc945f7cfe8041c0ca67871b8946458ae/tests/release/review_vma.py) · [실행 결과](https://github.com/Zbes/gow3_android_daedalus_fork/actions/runs/51827472670)

실제 소스의 분할·해제·매핑 함수를 임시 C 프로그램에 넣고, 운영체제 매핑과 GPU 알림은 테스트용 함수로 대체했습니다. 16 KiB 페이지 세 개에서 가운데 페이지를 해제했습니다.

| 비교 대상 | 해제 오프셋 | 오른쪽 영역의 시작 오프셋 |
| --- | ---: | ---: |
| 기존 유연 메모리 | 0 KiB | 0 KiB |
| PC 분할 수정 적용본 | 16 KiB | 32 KiB |

두 경우 모두 직접 메모리와 예약 영역의 기준값을 확인했습니다. 고정 주소 덮어쓰기에서는 기존 코드가 새 매핑만 알렸으며, 덮어쓰기를 금지한 경우에는 변경과 알림이 없었습니다. 실제 GPU의 동시 접근이나 실기 게임 장면을 재현한 테스트는 아닙니다.

배포용 `gow3-probe`는 기존 Bionic 패키지에 포함되어 있습니다. 이 파일을 변경하려면 실행기를 다시 빌드하고 부분 해제, 실패 시 복원, 64개 초과 일괄 매핑, 같은 주소의 재사용, GPU 대기 중 재진입을 기기에서 확인해야 합니다.

## English

The Android host test reproduced an incorrect backing offset on a flexible split. Releasing the middle of three 16 KiB pages freed offset 0 and left the right region at 0. With the upstream split correction applied only in the test, those offsets were 16 and 32 KiB. The fixed replacement path queued a new GPU map without retiring the old range.

The test uses source excerpts with stubbed OS mappings and GPU callbacks. It cannot attribute a scene-specific artifact to these paths. The shipped ARM64 runner is unchanged. A runner update needs checks for failed replacements, callback ordering, batches larger than 64 events, GPU re-entry and address reuse on hardware.
