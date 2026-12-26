package ro.cobrabm.fexdroid;

import android.content.Context;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Locale;

/** English/Korean strings for the Android in-game drawer and dialogs. */
final class UiText {
    private static final Map<String,String> KO = new LinkedHashMap<>();
    static {
        KO.put("Requested", "선택됨");
        KO.put("FastRPC unavailable", "FastRPC 연결 불가");
        KO.put("NPU setup failed", "NPU 초기화 실패");
        KO.put("NPU processing failed", "NPU 처리 실패");
        KO.put("NPU results late", "NPU 결과 지연");
        KO.put("Screen mode", "화면 모드");
        KO.put("Centered 16:9", "16:9 중앙 정렬");
        KO.put("Stretch to fill", "화면에 맞게 늘리기");
        KO.put("God of War III game folder", "God of War III 게임 폴더");
        KO.put("Choose folder", "폴더 선택");
        KO.put("Not a God of War III folder", "God of War III 게임 폴더가 아닙니다.");
        KO.put("Choose again", "다시 선택");
        KO.put("For God of War III 1.09 offline play. They switch at once, while you play.", "God of War III 1.09 오프라인용입니다. 플레이 중에 즉시 적용됩니다.");
        KO.put("Current-frame Qualcomm filter only. No temporal accumulation. The game stays at the selected resolution; it does not upscale to 720p or 1080p.", "현재 프레임에만 Qualcomm 필터를 적용합니다. 이전 프레임을 누적하거나 720p 또는 1080p로 확대하지 않고 선택한 해상도를 유지합니다.");
        KO.put("Current-frame Qualcomm filter only. No temporal accumulation. Uses the game resolution selected above; requires restart. Very high resolutions can use significantly more GPU memory.", "현재 프레임에만 Qualcomm 필터를 적용합니다. 위에서 선택한 해상도를 사용하며 재시작이 필요합니다. 고해상도에서는 GPU 메모리 사용량이 크게 늘어날 수 있습니다.");
        KO.put("Engine active: ", "엔진 작동 중 · ");
        KO.put(" real FPS / ", " 실제 FPS / ");
        KO.put(" displayed FPS", " 표시 FPS");
        KO.put("Not active yet: enable it and start the game with your own Lossless.dll.", "아직 작동하지 않습니다. 보유한 Lossless.dll을 가져오고 기능을 켠 뒤 게임을 실행하세요.");
        KO.put("RAM measures the device. BAT is battery temperature. Watts estimate total battery drain while unplugged.", "RAM은 기기 전체의 메모리 사용량입니다. 배터리 온도와 함께 방전 중에는 기기 전체의 추정 소비전력(W)을 표시합니다.");
        KO.put("Show performance HUD", "성능 HUD 표시");
        KO.put("Horizontal position", "가로 위치");
        KO.put("Vertical position", "세로 위치");
        KO.put("Left", "왼쪽");
        KO.put("Center", "가운데");
        KO.put("Right", "오른쪽");
        KO.put("Top", "위");
        KO.put("Middle", "가운데");
        KO.put("Bottom", "아래");
        KO.put("Performance HUD", "성능 HUD");
        KO.put("Cannot save performance HUD settings.", "HUD 설정을 저장할 수 없습니다.");
        KO.put("Bloodframe · Native frame generation", "Bloodframe · 네이티브 프레임 생성");
        KO.put("Performance model (recommended)", "성능 모델 (권장)");
        KO.put("FP16 shaders · Adreno 830 (recommended)", "FP16 셰이더 · Adreno 830 (권장)");
        KO.put("Motion flow: %.2f (lower = faster)", "모션 흐름 %.2f (낮을수록 빠름)");
        KO.put("Apply live", "즉시 적용");
        KO.put("Frame generation", "프레임 생성");
        KO.put("Lossless.dll found", "Lossless.dll 확인됨");
        KO.put("Lossless.dll missing: import it in Settings → General. The engine cannot start without it.", "Lossless.dll이 없습니다. 설정에서 가져와야 엔진을 시작할 수 있습니다.");
        KO.put("Native Bloodframe · directly adapted from Bloodborne Android. Generated frames are inserted between real game frames, using shaders in your own Lossless.dll.", "Bloodborne Android용 Bloodframe을 이식했습니다. 보유한 Lossless.dll의 셰이더로 게임 프레임 사이에 새 프레임을 생성합니다.");
        KO.put("The Bloodborne fix uses the original FP16 / FP32 SPIR-V shaders from Lossless.dll. Old DXBC translations may cause ghosting on Adreno 8xx.", "Lossless.dll의 원본 FP16 및 FP32 SPIR-V 셰이더를 사용합니다. 이전 DXBC 변환 방식에서는 Adreno 8xx에서 잔상이 생길 수 있습니다.");
        KO.put("OFF keeps centered 16:9. ON stretches to fill without cropping. System bars stay hidden in both modes.", "끄면 16:9로 중앙에 표시하고 켜면 잘림 없이 화면을 채웁니다. 시스템 표시줄은 항상 숨깁니다.");
        KO.put("DODGE", "회피");
        KO.put("DRAG", "드래그");
        KO.put("DONE", "완료");
        KO.put("Anisotropic filtering", "비등방성 필터링");
        KO.put("Game default", "게임 기본값");
        KO.put("Quick menu", "빠른 메뉴");
        KO.put("A / ✕  Select       B / ○  Back", "A / ✕  선택       B / ○  돌아가기");
        KO.put("Swipe left to resume", "왼쪽으로 밀어 게임 계속하기");
        KO.put("Game", "게임");
        KO.put("Resume game", "게임 계속하기");
        KO.put("Restart game", "게임 재시작");
        KO.put("Unsaved progress is lost", "저장하지 않은 진행 상황이 사라집니다.");
        KO.put("Restart God of War III?", "God of War III를 다시 시작할까요?");
        KO.put("Any unsaved progress will be lost.", "저장하지 않은 진행 상황이 사라집니다.");
        KO.put("Cancel", "취소");
        KO.put("Restart", "다시 시작");
        KO.put("Graphics", "그래픽");
        KO.put("Graphics settings", "그래픽 설정");
        KO.put("Controls", "조작");
        KO.put("Press a controller button first", "먼저 패드 버튼을 누르세요");
        KO.put("Swap Square/Triangle", "네모와 세모 버튼 바꾸기");
        KO.put("On-screen controller", "화면 터치 패드");
        KO.put("Edit controller layout", "버튼 위치 편집");
        KO.put("Drag and resize the buttons", "버튼을 끌어 위치와 크기 조절");
        KO.put("Reset controller layout", "버튼 위치 초기화");
        KO.put("CPU mode", "CPU 모드");
        KO.put("Restarting the game loses unsaved progress.", "재시작하면 저장하지 않은 진행 상황이 사라집니다.");
        KO.put("Preparing local ARM64 compilation…", "ARM64 컴파일 준비 중…");
        KO.put("Compiling ARM64 on this device…", "이 기기에서 ARM64 컴파일 중…");
        KO.put("Local ARM64 compilation complete. Return and start the game.", "ARM64 컴파일을 마쳤습니다. 돌아가서 게임을 시작하세요.");
        KO.put("ARM64 AOT requires a compatible ARMv8.2 CPU.", "ARM64 AOT에는 ARMv8.2 호환 CPU가 필요합니다.");
        KO.put("The Android linker could not load a required library for ARM64 startup. See logs/last-game-exit.log.", "Android 링커가 ARM64 실행에 필요한 라이브러리를 불러오지 못했습니다. logs/last-game-exit.log를 확인하세요.");
        KO.put("Local ARM64 compilation failed. See logs/android-game.log.", "ARM64 컴파일에 실패했습니다. logs/android-game.log를 확인하세요.");
        KO.put("Optional quality reductions. Restart required.", "화질을 낮춰 부하를 줄입니다. 재시작이 필요합니다.");
        KO.put("Exit", "종료");
        KO.put("Return to launcher", "런처로 돌아가기");
        KO.put("Return to launcher?", "런처로 돌아갈까요?");
        KO.put("Return", "돌아가기");
        KO.put("Quit game", "게임 종료");
        KO.put("Quit God of War III?", "God of War III를 종료할까요?");
        KO.put("Quit", "종료");
        KO.put("God of War III for Android", "Android용 God of War III");
        KO.put("Restarting God of War III…", "God of War III 재시작 중…");
        KO.put("Starting God of War III…", "God of War III 시작 중…");
        KO.put("No upscaling", "업스케일링 끄기");
        KO.put("no FPS limit", "FPS 제한 없음");
        KO.put(" FPS limit", " FPS 제한");
        KO.put("Off", "꺼짐");
        KO.put("On", "켜짐");
        KO.put("Startup black screen fix", "시작 시 검은 화면 수정");
        KO.put("Texture corruption fix", "텍스처 깨짐 수정");
        KO.put("OFF keeps the original arena. Texture errors or crashes may occur, especially at higher resolutions. Requires restart.", "끄면 기존 비디오 메모리 영역을 유지합니다. 특히 고해상도에서 텍스처 오류나 강제 종료가 생길 수 있습니다. 재시작이 필요합니다.");
        KO.put("Render resolution", "렌더링 해상도");
        KO.put("Choose the game rendering resolution. Changes apply after restart.", "게임을 렌더링할 해상도를 선택하세요. 재시작하면 적용됩니다.");
        KO.put("Image", "화면");
        KO.put("Sharpening", "선명도 향상");
        KO.put("Sharpness: ", "선명도 ");
        KO.put("Show FPS", "FPS 표시");
        KO.put("Game effects", "그래픽 효과");
        KO.put("Disable dynamic shadows", "동적 그림자 끄기");
        KO.put("MSAA 1x (experimental)", "MSAA 1x (실험 기능)");
        KO.put("Coarse shading of transparent effects", "투명 효과 셰이딩 정밀도 낮추기");
        KO.put("Texture LOD +0.5", "텍스처 LOD +0.5");
        KO.put("Optional quality reductions. Transparent VRS is not particle count; texture LOD is not geometry LOD. Restart required.", "선택적으로 화질을 낮춥니다. 투명 효과 VRS는 입자 수를 유지하며 텍스처 LOD는 지오메트리에 영향을 주지 않습니다. 재시작이 필요합니다.");
        KO.put("FPS limit", "FPS 제한");
        KO.put("Unlimited", "제한 없음");
        KO.put("30 (the game's own)", "30 (게임 기본값)");
        KO.put("Above 30 uses the community frame-rate patch (game timing follows the real frame time).", "30을 넘기면 실제 프레임 시간에 맞춰 진행 속도를 조절하는 커뮤니티 패치를 적용합니다.");
        KO.put("Apply & restart", "적용 후 재시작");
        KO.put("Apply", "적용");
        KO.put("The settings could not be saved.", "설정을 저장할 수 없습니다.");
        KO.put("Frames", "프레임");
        KO.put("2× frames", "프레임 2배");
        KO.put("3× frames", "프레임 3배");
        KO.put("4× frames", "프레임 4배");
        KO.put("Flow scale", "흐름 배율");
        KO.put("Performance mode", "성능 모드");
        KO.put("1.0 (best quality)", "1.0 (최고 품질)");
        KO.put("0.25 (fastest)", "0.25 (가장 빠름)");
        KO.put("Game settings", "게임 설정");
        KO.put("Cheats", "치트");
        KO.put("Cheats applied", "치트 적용 완료");
        KO.put("The cheats could not be saved", "치트를 저장할 수 없습니다.");
        KO.put("Skip the online/offline screen", "온라인 및 오프라인 선택 화면 건너뛰기");
        KO.put("Start straight at the main menu, offline (there is no PSN here)", "오프라인으로 메인 메뉴에 바로 진입합니다. PSN은 지원하지 않습니다.");
        KO.put("Free camera", "자유 시점");
        KO.put("Toggle it with Cross + L3", "엑스 버튼과 L3를 함께 눌러 전환");
        KO.put("Debug menu", "디버그 메뉴");
        KO.put("The game's own debug menu; needs its font files", "게임 내 디버그 메뉴에 필요한 글꼴 파일이 있어야 합니다.");
        KO.put("Infinite health", "체력 무한");
        KO.put("Your HP refills to full every frame", "매 프레임마다 체력을 모두 회복합니다.");
        KO.put("These are patches to the game: Apply restarts it (unsaved progress is lost).", "패치를 적용하면 게임이 재시작되며 저장하지 않은 진행 상황이 사라집니다.");
        KO.put("Open game menu", "게임 메뉴 열기");
        KO.put("Controller style", "컨트롤러 스타일");
        KO.put("Actions", "동작형");
        KO.put("Classic", "클래식");
        KO.put("Frame generation (Bloodframe)", "프레임 생성 (Bloodframe)");
        KO.put("GSR2 spatial filter (no temporal)", "GSR2 공간 필터 (현재 프레임만)");
        KO.put("MSAA 1x", "MSAA 1x");
        KO.put("OK", "확인");
        KO.put("Enter text", "텍스트 입력");
        KO.put("No FPS limit", "FPS 제한 없음");
        KO.put("Restoring controller layout", "버튼 배치 복원 중");
        KO.put("x (native)", "배 (원본)");
        KO.put("Start the game before capturing GSR2.", "GSR2 캡처 전에 게임을 시작하세요.");
        KO.put("Online/offline screen shown", "온라인 및 오프라인 선택 화면 표시");
        KO.put("Options", "옵션");
        KO.put("No mods installed", "설치된 모드 없음");
        KO.put("Runtime installation failed", "런타임 설치 실패");
        KO.put("Target FPS", "목표 FPS");
        KO.put("The engine and virtual VBlank follow the selected FPS. Screen refresh does not lower the rendering target.", "게임 엔진과 가상 수직 동기는 선택한 FPS를 따릅니다. 화면 주사율에 따라 렌더링 목표가 낮아지지 않습니다.");
        KO.put("Graphics initialization failed (Vulkan/Turnip). See logs/android-game.log.", "그래픽 초기화에 실패했습니다. Vulkan 또는 Turnip 설정과 게임 로그를 확인하세요.");
        KO.put("Game folder is unavailable. Return to the launcher and choose it again.", "게임 폴더에 접근할 수 없습니다. 런처로 돌아가 다시 선택하세요.");
        KO.put("Installing God of War III runtime…","God of War III 런타임 설치 중…");
        KO.put("Native (1280×720)","원본 (1280×720)");
        KO.put("Quality (854×480)","품질 (854×480)");
        KO.put("Performance (640×360)","성능 (640×360)");
        KO.put("Ultra Performance (426×240)","최고 성능 (426×240)");
        KO.put("Chromatic aberration","색수차");
        KO.put("Depth of field","피사계 심도");
        KO.put("Motion blur","모션 블러");
        KO.put("Ambient occlusion (SSAO)","주변광 차폐 (SSAO)");
        KO.put("Game's own anti-aliasing","게임 기본 안티앨리어싱");
        KO.put("Shadows from dynamic lights","동적 광원 그림자");
        KO.put("Screen-space reflections (not in the original)","화면 공간 반사 (원작 미지원)");
        KO.put("Frame generation state could not be written","프레임 생성 설정을 저장할 수 없습니다.");
        KO.put("Imported Lossless.dll required; engine remains off","Lossless.dll을 가져와야 프레임 생성을 켤 수 있습니다.");
        KO.put("Bloodframe disabled","Bloodframe 꺼짐");
        KO.put("Expand video arena","비디오 메모리 영역 확장");
        KO.put("Fullscreen","전체 화면");
        KO.put("Off (default)","꺼짐 (기본값)");
        KO.put("Choose the God of War III game folder.","God of War III 게임 폴더를 선택하세요.");
        KO.put("Choose your God of War III game folder (e.g. CUSA01740, the folder with eboot.bin).","eboot.bin이 들어 있는 게임 폴더(예: CUSA01741)를 선택하세요.");
    }

    static Locale locale(Context context) {
        String code=context.getSharedPreferences("gow3",Context.MODE_PRIVATE).getString("language","en");
        return "ko".equals(code) ? Locale.KOREAN : Locale.ENGLISH;
    }

    // Keep the original game locale for both supported UI languages.
    static String gameLanguage(Context context) { return "1"; }

    static String get(Context context, String text) {
        if (text==null) return null;
        Locale lang=locale(context);
        if (lang.equals(Locale.ENGLISH)) return text;
        Map<String,String> dict=KO;
        String translated = dict.get(text);
        if (translated != null) return translated;
        for (Map.Entry<String,String> entry : dict.entrySet()) {
            if (text.equals(entry.getKey().toUpperCase(Locale.ROOT)))
                return entry.getValue().toUpperCase(lang);
        }
        // Translate individual summary segments (e.g. "On · Left / Top")
        // without changing their dynamic values, paths or version numbers.
        if (text.contains(" · ") || text.contains(" / ")) {
            String separator=text.contains(" · ")?" · ":" / ";
            String[] parts=text.split(java.util.regex.Pattern.quote(separator),-1);
            for(int i=0;i<parts.length;i++) parts[i]=get(context,parts[i]);
            return String.join(separator,parts);
        }
        for (String key : new String[]{"God of War III for Android", "No upscaling", "no FPS limit", " FPS limit", "Sharpness: ", "x (native)"})
            text = text.replace(key, dict.get(key));
        return text;
    }
    private UiText() {}
}
