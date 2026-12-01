#!/usr/bin/env python3
"""Build a locally signed APK using the installed Android SDK and JDK without a Gradle download."""
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
TOOLS = SDK / "build-tools/34.0.0"
ANDROID = SDK / "platforms/android-34/android.jar"
SRC = ROOT / "src/main"
OUT = ROOT / "build"
OUT.mkdir(exist_ok=True)


def run(*args):
    subprocess.run([str(arg) for arg in args], check=True)


with tempfile.TemporaryDirectory(dir=OUT) as workspace:
    tmp = Path(workspace)
    classes = tmp / "classes"
    classes.mkdir()
    gen = tmp / "gen"
    gen.mkdir()
    manifest = tmp / "AndroidManifest.xml"
    manifest.write_text((SRC / manifest.name).read_text().replace("<manifest ", '<manifest package="com.codexbar.android" ', 1))
    run(TOOLS / "aapt2", "compile", "--dir", SRC / "res", "-o", tmp / "res.zip")
    run(TOOLS / "aapt2", "link", "-I", ANDROID, "--manifest", manifest, "--min-sdk-version", "26",
        "--target-sdk-version", "34", "--version-code", "4", "--version-name", "1.0",
        "--java", gen, "-o", tmp / "resources.apk", tmp / "res.zip")
    run("javac", "-source", "8", "-target", "8", "-encoding", "UTF-8", "-bootclasspath", str(ANDROID) + os.pathsep + str(TOOLS / "core-lambda-stubs.jar"), "-d", classes,
        *sorted((SRC / "java").rglob("*.java")), *gen.rglob("*.java"))
    jar = tmp / "classes.jar"
    with zipfile.ZipFile(jar, "w") as output:
        for file in classes.rglob("*.class"):
            output.write(file, file.relative_to(classes))
    run(TOOLS / "d8", "--min-api", "26", "--lib", ANDROID, "--output", tmp, jar)
    with zipfile.ZipFile(tmp / "resources.apk", "a") as output:
        output.write(tmp / "classes.dex", "classes.dex", compress_type=zipfile.ZIP_DEFLATED)
    run(TOOLS / "zipalign", "-f", "4", tmp / "resources.apk", tmp / "aligned.apk")
    keydir = Path.home() / ".android"
    keydir.mkdir(mode=0o700, exist_ok=True)
    key = keydir / "codexbar-local.p12"
    if not key.exists():
        os.umask(0o077)
        run("keytool", "-genkeypair", "-keystore", key, "-storetype", "PKCS12", "-storepass", "android",
            "-alias", "codexbar", "-dname", "CN=CodexBar Local Build", "-keyalg", "RSA", "-keysize", "3072",
            "-validity", "10000", "-noprompt")
    apk = tmp / "CodexBar.apk"
    run(TOOLS / "apksigner", "sign", "--ks", key, "--ks-pass", "pass:android", "--out", apk, tmp / "aligned.apk")
    run(TOOLS / "apksigner", "verify", "--verbose", apk)
    apk.replace(OUT / apk.name)
    print(OUT / apk.name)
