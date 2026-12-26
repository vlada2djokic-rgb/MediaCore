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
official,candidate=map(Path,sys.argv[1:3])
require(hashlib.sha256(official.read_bytes()).hexdigest()=="b89aab3aa8f5c63ba83b21d1c23608eb7bc4d7f881ac7811f056132e30eeae38","production digest")
require("c1d9fc9280944421edfe78516036363710811a2bea4942dca788dddb81afbaf4" in output("apksigner","verify","--print-certs",str(official)),"production signer")
for apk in [official,candidate]:
    badging=output("aapt","dump","badging",str(apk))
    require("name='rs.mediacore.mobile' versionCode='19' versionName='2.2.1'" in badging and "application-debuggable" not in badging and "targetSdkVersion:'35'" in badging,"package "+apk.name)
    with zipfile.ZipFile(apk) as z: require(z.testzip() is None,"zip "+apk.name)
require(output("aapt","dump","permissions",str(official))==output("aapt","dump","permissions",str(candidate)),"permission parity")
with zipfile.ZipFile(official) as a, zipfile.ZipFile(candidate) as b:
    for file in ("res/raw/aurora.mp3","res/font/onest.ttf"):
        if file in a.namelist(): require(a.read(file)==b.read(file),file)
    diff=[n for n in set(a.namelist())|set(b.namelist()) if not n.startswith("META-INF/") and (n not in a.namelist() or n not in b.namelist() or a.read(n)!=b.read(n))]
    require(not diff, "identical uncompressed payload outside META-INF "+str(sorted(diff)[:10]))
suites=[ET.parse(f).getroot() for d in ("build/test-results/testReleaseUnitTest","provider/build/test-results/test") for f in Path(d).glob("TEST-*.xml")]
counts={k:sum(int(s.get(k,0)) for s in suites) for k in ("tests","skipped","errors","failures")}
print(counts)
require(counts["tests"]-counts["skipped"]>=61 and not counts["errors"]+counts["failures"],"unit tests")
