#!/usr/bin/env python3
"""Build Philot 0.2.0 = Philot 0.1.15 + built-in rootless injector.

Pipeline:
  1. javac the injector UI (com.philot.app.inject.*)
  2. R8 shrink it together with the NPatch engine -> classes2.dex
  3. patch Philot's binary manifest (add InjectActivity, version 0.2.0)
  4. baksmali Philot's classes.dex, inject Entry.attach() into MainActivity,
     reassemble -> classes.dex
  5. repack APK, add NPatch payload assets, zipalign, sign
"""

import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
WS = ROOT.parent
TOOLS = WS / "tools"
GP = WS / "gp-philot"

PHILOT_APK = Path(r"C:\Users\DEN0T\Downloads\Philot-0.1.15-online-login.apk.1")
JDK17 = TOOLS / "jdk17" / "jdk-17.0.21.1+2"
JDK21 = TOOLS / "jdk-21.0.2"
BUILDTOOLS = TOOLS / "buildtools" / "android-15"
ANDROID_JAR = TOOLS / "platform-35" / "android-35" / "android.jar"
D8_JAR = BUILDTOOLS / "lib" / "d8.jar"
NPATCH_JAR = TOOLS / "npatch" / "npatch-cli-v1.1.0.jar"
NPATCH_NO_BC = GP / "third_party" / "npatch-no-bc.jar"
BC_LIB = GP / "third_party" / "bc-lib.jar"
R8_RULES = ROOT / "third_party" / "r8-rules.pro"
SHIZUKU_JARS = [
    ROOT / "third_party" / "shizuku-api-classes.jar",
    ROOT / "third_party" / "shizuku-provider-classes.jar",
    ROOT / "third_party" / "shizuku-shared-classes.jar",
    ROOT / "third_party" / "shizuku-aidl-classes.jar",
]
KEYSTORE = Path(os.environ.get("PHILOT_KEYSTORE", str(TOOLS / "your-release.jks")))
KS_PASS = os.environ.get("PHILOT_KEYSTORE_PASS", "")
KS_ALIAS = os.environ.get("PHILOT_KEY_ALIAS", "philot")
VERSION_NAME = "0.1.16"
VERSION_CODE = "1"
WITH_PROVIDER = "1"
INJECT_ENTRY = True
OUTPUT_SUFFIX = ""

BUILD = ROOT / "build"
DIST = ROOT / "dist"
SRC = ROOT / "src"

M2 = TOOLS / "m2"
SMALI_CP = ";".join(str(M2 / j) for j in [
    "smali-2.5.2.jar", "dexlib2-2.5.2.jar", "util-2.5.2.jar",
    "guava-27.1-android.jar", "antlr-runtime-3.5.2.jar", "jcommander-1.64.jar",
])
BAKSMALI_CP = ";".join(str(M2 / j) for j in [
    "baksmali-2.5.2.jar", "dexlib2-2.5.2.jar", "util-2.5.2.jar",
    "guava-27.1-android.jar", "antlr-runtime-3.5.2.jar", "jcommander-1.64.jar",
])


def log(msg):
    print(f"[philot] {msg}", flush=True)


def run(cmd, cwd=None, check=True, env_extra=None):
    env = dict(os.environ)
    env["JAVA_HOME"] = str(JDK17)
    env["PATH"] = str(JDK17 / "bin") + os.pathsep + env.get("PATH", "")
    if env_extra:
        env.update(env_extra)
    log("$ " + " ".join(str(c) for c in cmd))
    p = subprocess.run([str(c) for c in cmd], cwd=cwd, env=env, text=True,
                       encoding="utf-8", errors="replace",
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if p.stdout:
        print(p.stdout.rstrip())
    if check and p.returncode != 0:
        raise SystemExit(f"command failed ({p.returncode}): {cmd[0]}")
    return p


def prepare():
    for d in (BUILD, DIST):
        d.mkdir(parents=True, exist_ok=True)
    if not PHILOT_APK.is_file():
        raise SystemExit(f"missing input APK: {PHILOT_APK}")
    if not NPATCH_NO_BC.is_file():
        raise SystemExit(f"missing {NPATCH_NO_BC}; build gp-philot first")
    if not KEYSTORE.is_file():
        run([JDK17 / "bin" / "keytool.exe", "-genkeypair", "-keystore", KEYSTORE,
             "-storepass", KS_PASS, "-keypass", KS_PASS, "-alias", KS_ALIAS,
             "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
             "-dname", "CN=Philot, OU=Philot, O=Philot, C=CN"])


def compile_injector():
    classes = BUILD / "classes"
    if classes.exists():
        shutil.rmtree(classes)
    classes.mkdir(parents=True)
    aidl_gen = BUILD / "aidl-gen"
    if aidl_gen.exists():
        shutil.rmtree(aidl_gen)
    aidl_gen.mkdir(parents=True)
    aidl_files = sorted(SRC.rglob("*.aidl"))
    if aidl_files:
        log(f"aidl {len(aidl_files)} interface(s)")
        for aidl in aidl_files:
            run([BUILDTOOLS / "aidl.exe", "--lang=java",
                 "-o" + str(aidl_gen), "-I" + str(SRC), aidl])
    sources = sorted(SRC.rglob("*.java")) + sorted(aidl_gen.rglob("*.java"))
    log(f"javac {len(sources)} source(s)")
    cp = ";".join(str(p) for p in [ANDROID_JAR] + SHIZUKU_JARS)
    run([JDK17 / "bin" / "javac.exe", "-source", "8", "-target", "8", "-encoding", "UTF-8",
         "-Xlint:-options", "-nowarn", "-classpath", cp, "-d", classes] + sources)
    jar = BUILD / "inject-classes.jar"
    if jar.exists():
        jar.unlink()
    with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as z:
        for path in sorted(classes.rglob("*.class")):
            z.write(path, path.relative_to(classes).as_posix())
    return jar


def shrink(jar):
    dexdir = BUILD / "dex"
    if dexdir.exists():
        shutil.rmtree(dexdir)
    dexdir.mkdir(parents=True)
    log("R8 shrink injector + NPatch engine + Shizuku")
    run([JDK17 / "bin" / "java.exe", "-cp", D8_JAR, "com.android.tools.r8.R8",
         "--release", "--min-api", "29",
         "--lib", ANDROID_JAR, "--lib", BC_LIB,
         "--output", dexdir, "--pg-conf", R8_RULES,
         jar, NPATCH_NO_BC] + SHIZUKU_JARS)
    dexes = sorted(dexdir.glob("classes*.dex"))
    if not dexes:
        raise SystemExit("R8 produced no dex")
    for i, d in enumerate(dexes):
        log(f"{d.name} {d.stat().st_size} bytes")
    return dexes


def patch_manifest():
    out = BUILD / "AndroidManifest.xml"
    tool_classes = BUILD / "tools"
    src_tool = ROOT / "tools" / "ManifestPatcher.java"
    manifest_exe = tool_classes / "ManifestPatcher.class"
    if not manifest_exe.is_file() or manifest_exe.stat().st_mtime < src_tool.stat().st_mtime:
        tool_classes.mkdir(parents=True, exist_ok=True)
        run([JDK21 / "bin" / "javac.exe", "-cp", NPATCH_JAR,
             "-d", tool_classes, src_tool])
    run([JDK21 / "bin" / "java.exe",
         "-cp", str(NPATCH_JAR) + ";" + str(tool_classes),
         "ManifestPatcher", PHILOT_APK, out, VERSION_NAME, VERSION_CODE,
         "com.philot.app.inject.InjectActivity", WITH_PROVIDER])
    return out


def smali_escape(s):
    out = []
    for ch in s:
        if ch == '"':
            out.append('\\"')
        elif ch == '\\':
            out.append('\\\\')
        elif ch == '\n':
            out.append('\\n')
        elif ord(ch) < 128:
            out.append(ch)
        else:
            out.append('\\u%04x' % ord(ch))
    return ''.join(out)


def patch_classes_dex():
    smali = BUILD / "smali"
    if smali.exists():
        shutil.rmtree(smali)
    smali.mkdir(parents=True)
    log("baksmali Philot classes.dex")
    run([JDK17 / "bin" / "java.exe", "-cp", BAKSMALI_CP,
         "org.jf.baksmali.Main", "d", PHILOT_APK, "-o", smali])

    # 版本号
    build_config = smali / "com" / "philot" / "app" / "BuildConfig.smali"
    bc = build_config.read_text(encoding="utf-8")
    bc = bc.replace(".field public static final VERSION_CODE:I = 0x0",
                    ".field public static final VERSION_CODE:I = 0x1")
    bc = bc.replace('.field public static final VERSION_NAME:Ljava/lang/String; = "0.1.15"',
                    '.field public static final VERSION_NAME:Ljava/lang/String; = "%s"' % VERSION_NAME)
    build_config.write_text(bc, encoding="utf-8")

    # 更新说明
    home = smali / "com" / "philot" / "app" / "ui" / "page" / "HomePage.smali"
    hs = home.read_text(encoding="utf-8")
    m = re.search(r'UPDATE_TEXT:Ljava/lang/String; = "(.*)"', hs)
    if m:
        note = ("v%s 更新内容\n"
                "1. 新增「免root安装」入口：无 Root 把 Philot 注入 Phigros，可与原版共存\n"
                "2. 支持 Shizuku 提取已安装的 Phigros\n"
                "3. 灌注页跟随主题配色\n"
                "4. 其余功能保持不变" % VERSION_NAME)
        hs = hs.replace(m.group(1), smali_escape(note))
        home.write_text(hs, encoding="utf-8")
        log("updated HomePage update text")

        # updateNotice() 里给旧文案写死了高亮区间 0x9c..0xdb，新文案更短会越界。
        # 把区间改成 0..0（合法空 span），既保留文字又不会崩。
        hs = home.read_text(encoding="utf-8")
        start = hs.find(".method private updateNotice")
        end = hs.find(".end method", start)
        body = hs[start:end]
        body = body.replace("const/16 p0, 0xdb", "const/16 p0, 0x0")
        body = body.replace("const/16 v3, 0x9c", "const/16 v3, 0x0")
        home.write_text(hs[:start] + body + hs[end:], encoding="utf-8")
        log("neutralized updateNotice highlight span")

    # 关于页免责声明：在原有红字段落后追加改包/重签风险
    about = smali / "com" / "philot" / "app" / "ui" / "page" / "AboutPage.smali"
    if about.exists():
        at = about.read_text(encoding="utf-8")
        old_full = ("Phigros以及其中的曲目、曲绘和谱面，版权归鸽游和各位原作者所有。"
                    "请不要在官方相关账号、官方群聊、官方频道提起本模块！")
        risk = ("改包与重签名可能导致官方云存档、排行榜无法识别，"
                "且可能违反用户协议；禁止发布或分发任何改包，"
                "仅限自行修改、私下小范围使用，风险自担。")
        old_esc = smali_escape(old_full)
        new_esc = smali_escape(old_full + risk)
        if old_esc in at:
            at = at.replace(old_esc, new_esc)
            about.write_text(at, encoding="utf-8")
            log("appended signing risk to AboutPage disclaimer")
        else:
            log("WARN: AboutPage disclaimer text not found")

    main_smali = smali / "com" / "philot" / "app" / "ui" / "MainActivity.smali"
    if not INJECT_ENTRY:
        log("skip Entry.attach() injection (diagnostic build)")
    else:
        text = main_smali.read_text(encoding="utf-8")
        marker = ".method protected onCreate(Landroid/os/Bundle;)V"
        start = text.find(marker)
        if start < 0:
            raise SystemExit("MainActivity.onCreate not found")
        end = text.find(".end method", start)
        body = text[start:end]
        anchor = "    invoke-direct {p0}, Lcom/philot/app/ui/MainActivity;->applySystemBars()V"
        pos = body.rfind(anchor)
        if pos < 0:
            raise SystemExit("applySystemBars() not found in onCreate")
        line_end = body.find("\n", pos)
        if line_end < 0:
            line_end = len(body)
        injected = ("\n    :try_start_pj\n"
                    "    invoke-static {p0}, Lcom/philot/app/inject/Entry;->attach(Landroid/app/Activity;)V\n"
                    "    :try_end_pj\n"
                    "    .catch Ljava/lang/Throwable; {:try_start_pj .. :try_end_pj} :catch_pj\n"
                    "\n    :catch_pj\n")
        body = body[:line_end + 1] + injected + body[line_end + 1:]
        text = text[:start] + body + text[end:]
        main_smali.write_text(text, encoding="utf-8")
        log("injected Entry.attach() after applySystemBars() in MainActivity.onCreate")

        text = main_smali.read_text(encoding="utf-8")
        start = text.find(".method private toggleTheme()V")
        if start >= 0:
            end = text.find(".end method", start)
            body = text[start:end]
            body = body.replace(
                "invoke-direct {p0}, Lcom/philot/app/ui/MainActivity;->buildUi()V",
                "invoke-static {p0}, Lcom/philot/app/inject/UiFade;->toggleTheme(Landroid/app/Activity;)V")
            body = body.replace(
                "invoke-direct {p0}, Lcom/philot/app/ui/MainActivity;->applySystemBars()V", "")
            text = text[:start] + body + text[end:]
            main_smali.write_text(text, encoding="utf-8")
            log("theme switch now fades out/in around buildUi()")
        else:
            log("WARN: MainActivity.toggleTheme not found")

    dex = BUILD / "classes.dex"
    if dex.exists():
        dex.unlink()
    run([JDK17 / "bin" / "java.exe", "-cp", SMALI_CP,
         "org.jf.smali.Main", "assemble", smali, "-o", dex])
    return dex


def assemble(manifest, classes_dex, injector_dexes):
    out = BUILD / "unsigned.apk"
    if out.exists():
        out.unlink()
    log("repack Philot APK")
    with zipfile.ZipFile(PHILOT_APK, "r") as src, zipfile.ZipFile(out, "w") as dst:
        for info in src.infolist():
            name = info.filename
            if name.startswith("META-INF/") and name.upper().endswith((".SF", ".RSA", ".DSA", ".EC")):
                continue
            if name == "AndroidManifest.xml":
                data = manifest.read_bytes()
            elif name == "classes.dex":
                continue  # replaced below
            else:
                data = src.read(name)
            zi = zipfile.ZipInfo(name, info.date_time)
            zi.compress_type = info.compress_type
            zi.external_attr = info.external_attr
            zi.create_system = info.create_system
            dst.writestr(zi, data)

        # Philot 是 extractNativeLibs=false 的 embedded-dex 包：dex 必须 STORED（未压缩）
        dst.writestr("classes.dex", classes_dex.read_bytes(), zipfile.ZIP_STORED)
        for i, dex in enumerate(injector_dexes):
            dst.writestr(f"classes{i + 2}.dex", dex.read_bytes(), zipfile.ZIP_STORED)

        assets = GP / "app" / "assets"
        for rel in ("assets/npatch/loader.bin", "assets/npatch/metaloader.dex",
                    "assets/npatch/libnpatch.so", "assets/npatch.key", "assets/public.xml"):
            path = GP / "app" / rel
            dst.writestr(rel, path.read_bytes(), zipfile.ZIP_DEFLATED)
    return out


def sign(apk):
    aligned = BUILD / "aligned.apk"
    if aligned.exists():
        aligned.unlink()
    run([BUILDTOOLS / "zipalign.exe", "-f", "-p", "4", apk, aligned])
    final = DIST / f"Philot-{VERSION_NAME}{OUTPUT_SUFFIX}.apk"
    if final.exists():
        final.unlink()
    run([BUILDTOOLS / "apksigner.bat", "sign",
         "--ks", KEYSTORE, "--ks-pass", f"pass:{KS_PASS}",
         "--ks-key-alias", KS_ALIAS, "--key-pass", f"pass:{KS_PASS}",
         "--out", final, aligned])
    return final


def verify(final):
    run([BUILDTOOLS / "apksigner.bat", "verify", "--print-certs", final])
    run([BUILDTOOLS / "aapt2.exe", "dump", "badging", final])


def main():
    global WITH_PROVIDER, INJECT_ENTRY, OUTPUT_SUFFIX
    argv = sys.argv[1:]
    if "--noshizuku" in argv:
        WITH_PROVIDER = "0"
        OUTPUT_SUFFIX = "-diag-noshizuku"
    if "--noinject" in argv:
        INJECT_ENTRY = False
        OUTPUT_SUFFIX = "-diag-bare" if "--noshizuku" in argv else "-diag-noinject"
    prepare()
    injector_jar = compile_injector()
    injector_dexes = shrink(injector_jar)
    manifest = patch_manifest()
    classes_dex = patch_classes_dex()
    unsigned = assemble(manifest, classes_dex, injector_dexes)
    final = sign(unsigned)
    verify(final)
    log(f"OK -> {final} ({final.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
