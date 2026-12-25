"""Exercise Android menu translation and the console language passed to the game."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class GameLanguageTests(unittest.TestCase):
    def test_english_default_and_opt_in_korean_keep_game_language(self):
        java = shutil.which('java') or '/usr/lib/jvm/java-17-openjdk-amd64/bin/java'
        if not Path(java).exists():
            self.skipTest('Host JVM unavailable')
        modules = subprocess.run([java, '--list-modules'], capture_output=True, text=True)
        if 'jdk.compiler@' not in modules.stdout:
            self.skipTest('JVM compiler module unavailable')
        sources = {
            'android/content/Context.java': '''package android.content;
public class Context {
 public static final int MODE_PRIVATE=0;
 private final String language;
 public Context(String language) { this.language=language; }
 public SharedPreferences getSharedPreferences(String name,int mode) { return new SharedPreferences(language); }
}''',
            'android/content/SharedPreferences.java': '''package android.content;
public class SharedPreferences {
 private final String language;
 public SharedPreferences(String language) { this.language=language; }
 public String getString(String key,String fallback) { return language==null ? fallback : language; }
}''',
            'ro/cobrabm/fexdroid/LanguageTest.java': '''package ro.cobrabm.fexdroid;
import android.content.Context;
public class LanguageTest {
 public static void main(String[] args) {
  java.util.Locale.setDefault(java.util.Locale.ENGLISH);
  Context en=new Context(null);
  Context ko=new Context("ko");
  assert UiText.get(ko,"Return to launcher").equals("런처로 돌아가기");
  assert UiText.get(ko,"On · Left / Top").equals("켜짐 · 왼쪽 / 위");
  assert UiText.get(ko,"GRAPHICS").equals("그래픽");
  assert UiText.gameLanguage(ko).equals("1");
  assert UiText.get(ko,"Classic").equals("클래식");
  assert UiText.get(en,"Graphics settings").equals("Graphics settings");
  for (java.util.Locale device : new java.util.Locale[]{java.util.Locale.KOREAN,
      java.util.Locale.ENGLISH, java.util.Locale.JAPANESE, new java.util.Locale("pt","BR")}) {
   java.util.Locale.setDefault(device);
   for (String saved : new String[]{null,"system","en","pt","zh","unknown"}) {
    Context context=new Context(saved);
    assert UiText.locale(context).equals(java.util.Locale.ENGLISH);
    assert UiText.gameLanguage(context).equals("1");
    assert UiText.get(context,"Classic").equals("Classic");
   }
   assert UiText.locale(ko).equals(java.util.Locale.KOREAN);
   assert UiText.get(ko,"Classic").equals("클래식");
  }
 }
}''',
        }
        sources['ro/cobrabm/fexdroid/UiText.java'] = (ROOT / 'android-launcher/app/src/main/java/ro/cobrabm/fexdroid/UiText.java').read_text()
        with tempfile.TemporaryDirectory() as directory:
            work = Path(directory)
            paths = []
            for name, content in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content)
                paths.append(str(path))
            subprocess.run([java, '-m', 'jdk.compiler/com.sun.tools.javac.Main', '-d', str(work / 'classes'), *paths],
                           check=True, capture_output=True, text=True, timeout=30)
            result = subprocess.run([java, '-ea', '-cp', str(work / 'classes'), 'ro.cobrabm.fexdroid.LanguageTest'],
                                    capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == '__main__':
    unittest.main()
