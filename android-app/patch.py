# Налаштування Android-проєкту після `npx cap add android`
import os, re, shutil
from PIL import Image
root = os.path.dirname(os.path.abspath(__file__))
app = os.path.join(root, 'android', 'app')
res = os.path.join(app, 'src', 'main', 'res')

# 1. Іконка застосунку з lockin-512.png
src = Image.open(os.path.join(root, '..', 'lockin-512.png')).convert('RGB')
for d, n in {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}.items():
    folder = os.path.join(res, 'mipmap-' + d)
    os.makedirs(folder, exist_ok=True)
    for f in os.listdir(folder):
        os.remove(os.path.join(folder, f))
    im = src.resize((n, n), Image.LANCZOS)
    im.save(os.path.join(folder, 'ic_launcher.png'))
    im.save(os.path.join(folder, 'ic_launcher_round.png'))
shutil.rmtree(os.path.join(res, 'mipmap-anydpi-v26'), ignore_errors=True)

# 2. Маленька біла іконка для сповіщень (блискавка)
drw = os.path.join(res, 'drawable')
os.makedirs(drw, exist_ok=True)
open(os.path.join(drw, 'ic_stat_lockin.xml'), 'w').write('''<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
<path android:fillColor="#FFFFFFFF" android:pathData="M14,2L5,14h6l-2,8l9,-12h-6z"/></vector>''')

# 3. Дозвіл на точні нагадування без окремого запиту
mf = os.path.join(app, 'src', 'main', 'AndroidManifest.xml')
m = open(mf).read()
if 'USE_EXACT_ALARM' not in m:
    m = m.replace('</manifest>', '    <uses-permission android:name="android.permission.USE_EXACT_ALARM" />\n</manifest>')
open(mf, 'w').write(m)

# 4. Підпис постійним ключем, щоб оновлення ставились поверх старої версії
bg = os.path.join(app, 'build.gradle')
g = open(bg).read()
ver = os.environ.get('GITHUB_RUN_NUMBER', '1')
g = re.sub(r'versionCode \d+', 'versionCode ' + ver, g)
g = re.sub(r'versionName "[^"]*"', 'versionName "1.' + ver + '"', g)
g += '''
android {
    signingConfigs {
        lockin {
            storeFile file('../../lockin.keystore')
            storePassword System.getenv('LOCKIN_KEY_PASSWORD')
            keyAlias 'lockin'
            keyPassword System.getenv('LOCKIN_KEY_PASSWORD')
        }
    }
    lint {
        checkReleaseBuilds false
        abortOnError false
    }
    buildTypes {
        release {
            signingConfig signingConfigs.lockin
            minifyEnabled false
        }
    }
}
'''
open(bg, 'w').write(g)

# 5. Звуки нагадувань у res/raw (lk_<звук>_<гучність>.ogg)
raw = os.path.join(res, 'raw')
os.makedirs(raw, exist_ok=True)
sd = os.path.join(root, '..', 'sounds')
for f in os.listdir(sd):
    if f.startswith('lk_') and f.endswith('.ogg'):
        shutil.copy(os.path.join(sd, f), os.path.join(raw, f))
# 6. Кнопки «Виконано»/«Через 30 хв» без відкриття застосунку
jd = os.path.join(app, 'src', 'main', 'java', 'io', 'github', 'shkliarihor', 'lockin')
os.makedirs(jd, exist_ok=True)
shutil.copy(os.path.join(root, 'native', 'BgActionReceiver.java'), os.path.join(jd, 'BgActionReceiver.java'))
m = open(mf).read()
if 'BgActionReceiver' not in m:
    m = m.replace('</application>', '        <receiver android:name=".BgActionReceiver" android:exported="false" />\n    </application>', 1)
open(mf, 'w').write(m)
assert 'BgActionReceiver' in m
lnm = os.path.join(root, 'node_modules', '@capacitor', 'local-notifications', 'android', 'src', 'main', 'kotlin', 'com', 'capacitorjs', 'plugins', 'localnotifications', 'LocalNotificationManager.kt')
k = open(lnm).read()
pat = re.compile(r'val actionPendingIntent = PendingIntent\.getActivity\(\s*context,\s*id \+ \(notificationAction\.id\?\.hashCode\(\) \?: 0\),\s*actionIntent,\s*flags\s*\)')
assert pat.search(k), 'LocalNotificationManager.kt: не знайшов місце для кнопок'
k = pat.sub('''val actionPendingIntent = if (notificationAction.id?.startsWith("bg_") == true) {
                    actionIntent.setClassName(context, context.packageName + ".BgActionReceiver")
                    actionIntent.action = "lockin.ACTION." + notificationAction.id
                    actionIntent.removeCategory(Intent.CATEGORY_LAUNCHER)
                    actionIntent.flags = 0
                    PendingIntent.getBroadcast(context, id + (notificationAction.id?.hashCode() ?: 0), actionIntent, flags)
                } else PendingIntent.getActivity(
                    context,
                    id + (notificationAction.id?.hashCode() ?: 0),
                    actionIntent,
                    flags
                )''', k, count=1)
open(lnm, 'w').write(k)
print('patched, versionCode', ver)
