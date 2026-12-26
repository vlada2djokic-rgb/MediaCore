"""Run from repository root with Python 3.10+ and Android SDK Build Tools 35."""
import os, subprocess, sys, hashlib, struct, zipfile
from pathlib import Path
from xml.etree import ElementTree as ET
def require(ok, what):
    if not ok: raise SystemExit("FAIL " + what)
    print("PASS", what)
for locale in ("en-US","sr"):
    folder=Path("fastlane/metadata/android")/locale
    for file,limit in (("title",30),("short_description",79),("full_description",4000),("changelogs/19",500)):
        value=(folder/(file+".txt")).read_text(encoding="utf8").strip()
        require(0<len(value)<=limit,locale+" "+file)
    screens=list((folder/"images/phoneScreenshots").glob("*.png"))
    require(len(screens)>=2,locale+" screenshots")
    for img in [folder/"images/icon.png"]+screens:
        raw=img.read_bytes()
        w,h=struct.unpack(">II",raw[16:24])
        require(raw[:8]==bytes.fromhex("89504e470d0a1a0a") and ((w,h)==(512,512) if img.name=="icon.png" else w>=320 and h>=320),str(img))
sdk=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
def output(tool,*args):
    ext=(".bat" if tool=="apksigner" else ".exe") if os.name=="nt" else ""
    return subprocess.check_output([str(sdk/(tool+ext)),*args],encoding="utf8",errors="replace")
for variant,suffix in (("release",""),("debug",".fdroidtest")):
    apk,=Path("build/outputs/apk",variant).glob("*.apk")
    badging=output("aapt","dump","badging",str(apk))
    name="2.2.1-fdroid"+("-test" if suffix else "")
    require(f"name='rs.mediacore.mobile{suffix}' versionCode='19' versionName='{name}'" in badging,variant+" identity")
    require(("application-debuggable" in badging)==bool(suffix),variant+" debug status")
    require("REQUEST_INSTALL_PACKAGES" not in output("aapt","dump","permissions",str(apk)),variant+" no installer permission")
    with zipfile.ZipFile(apk) as z:
        require(z.testzip() is None,variant+" integrity")
        require(all(b"api.github.com/repos/vlada2djokic-rgb/MediaCore/releases" not in z.read(n) for n in z.namelist() if n.endswith(".dex")),variant+" no GitHub updater")
    if suffix: output("apksigner","verify",str(apk))

suites=[ET.parse(f).getroot() for d in ("build/test-results/testReleaseUnitTest","provider/build/test-results/test") for f in Path(d).glob("TEST-*.xml")]
counts={k:sum(int(s.get(k,0)) for s in suites) for k in ("tests","skipped","errors","failures")}
print(counts)
require(counts["tests"]-counts["skipped"]>=61 and not counts["errors"]+counts["failures"],"unit tests")
