#!/usr/bin/env python3
"""Build a self-contained offline Windows x64 setup from the Maven multi-module repository.
Requires Python 3.9+. On Windows, finds or downloads a private JDK 21, Maven and NSIS.
Target machine needs none of these. Also supports Linux cross-compilation with local build tools.
"""
import argparse
import base64
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import re
import urllib.request
import zipfile

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
VERSION = "0.1.0"
MAVEN_VERSION = VERSION + "-SNAPSHOT"
JRE_URL = ("https://github.com/adoptium/temurin21-binaries/releases/download/"
           "jdk-21.0.13.1%2B2/OpenJDK21U-jre_x64_windows_hotspot_21.0.13.1_2.zip")
JRE_SHA = "e15ee1e54a5a3b38027a09cedfa87bc3348d7dd3ce50866dd3d9671d7fffc6c1"
PG_URL = "https://get.enterprisedb.com/postgresql/postgresql-17.11-1-windows-x64-binaries.zip"
PG_SHA = "6eabdf00d2893713b75db4336a23c3fdf505f056e217ec6e2e95d901750cfea3"
MAVEN_URL = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.9/apache-maven-3.9.9-bin.zip"
MAVEN_SHA = "4ec3f26fb1a692473aea0235c300bd20f0f9fe741947c82c1234cefd76ac3a3c"
NSIS_URL = "https://downloads.sourceforge.net/project/nsis/NSIS%203/3.11/nsis-3.11.zip"
NSIS_SHA = "c7d27f780ddb6cffb4730138cd1591e841f4b7edb155856901cdf5f214394fa1"
JDK_URL = ("https://github.com/adoptium/temurin21-binaries/releases/download/"
           "jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip")
JDK_SHA = "bbebea1469996b276683c9299c227b294f85c847039c82633218186a4ad4fbf2"

CH340_FILES = {
    "CH341M64.sys": "8f4b63a7366f1d71ce1a4740488485d3cfba80eb13a0aec619e11ec917df8dd0",
    "CH341PORTS.DLL": "7e2169a614c608475921c45ca9d73ad63cb3bc82b2198197e6aecb969b9ed0e4",
    "CH341PORTSA64.DLL": "16ad9a058df6b58ce8259e086275b81f663f43202a2b7f0da7a634c356203e1d",
    "CH341PT.DLL": "4fae54a4cc5cbfd5bd0a59b6aff3f888bebeb3c78521dadcdd1247b40012c580",
    "CH341PTA64.DLL": "9f8b6dbe2b81a720184f0a0a269e17a90ed6da9ecbb3fa3d9fa32d2b95ab1adc",
    "CH341S64.sys": "a8cb7cf5050f9d14106b27d45d50dfb85f6cb119c0e871e673743ad62ecaeed0",
    "CH341SER.CAT": "b44f551843d0e36319ab4e911d4579a866b175201980daa9e8973919ad3fb1fe",
    "CH341SER.INF": "fb573086ee1b6f65d68a330cc4b48350439e3327c85292fc455b3588dff053a3",
    "CH341SER.sys": "2e8a6011677450461adc019a3bcc1829424924cf0ee91906ce0e05ccecff370f",
}

def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

def stage_ch340(payload):
    source = HERE / "drivers" / "ch340"
    destination = payload / "drivers" / "ch340"
    destination.mkdir(parents=True)
    for name, expected in CH340_FILES.items():
        path = source / name
        if not path.is_file() or sha256(path) != expected:
            raise RuntimeError(f"Драйвер CH340 повреждён или отсутствует: {path}. "
                               "Повторно распакуйте архив обновления установщика.")
        shutil.copy2(path, destination / name)

def acquire(cache, name, url, expected):
    target = cache / name
    if target.exists():
        if sha256(target) != expected:
            raise RuntimeError(f"SHA256 mismatch of {target}; delete invalid cached file and retry")
        return target
    temp = target.with_suffix(".part")
    try:
        print("Downloading", name, flush=True)
        request = urllib.request.Request(url, headers={"User-Agent": "Chingu-Installer-Build/0.1.0"})
        with urllib.request.urlopen(request, timeout=120) as source, temp.open("wb") as output:
            shutil.copyfileobj(source, output)
        if sha256(temp) != expected:
            raise RuntimeError("SHA256 mismatch: " + name)
        temp.replace(target)
    finally:
        temp.unlink(missing_ok=True)
    return target

def execute(*command, cwd=REPO, env=None):
    command = [str(x) for x in command]
    print(">", subprocess.list2cmdline(command), flush=True)
    invocation = command
    if os.name == "nt" and Path(command[0]).suffix.lower() in (".cmd", ".bat"):
        # CreateProcess must launch cmd.exe for a batch file. Quote each argument
        # and wrap the complete command for cmd's /S /C parsing rule.
        if any('"' in a or '\r' in a or '\n' in a or '%' in a for a in command):
            raise RuntimeError("Неподдерживаемые символы в пути к Maven или аргументах: % или кавычки")
        line = " ".join('"' + a + '"' for a in command)
        cmd = (env or os.environ).get("COMSPEC", r"C:\Windows\System32\cmd.exe")
        invocation = '"' + cmd + '" /D /V:OFF /S /C "' + line + '"'
    subprocess.run(invocation, cwd=cwd, env=env, check=True)

def extract(archive, target, accept):
    with zipfile.ZipFile(archive) as z:
        for member in z.infolist():
            parts = Path(member.filename).parts
            if len(parts) < 2:
                continue
            relative = Path(*parts[1:])
            if relative.is_absolute() or ".." in relative.parts:
                raise RuntimeError("Unsafe ZIP path")
            if not accept(relative):
                continue
            dest = target / relative
            if member.is_dir():
                dest.mkdir(parents=True, exist_ok=True)
            else:
                dest.parent.mkdir(parents=True, exist_ok=True)
                with z.open(member) as f, dest.open("wb") as out:
                    shutil.copyfileobj(f, out)

def postgres_runtime(path):
    if len(path.parts) == 1:
        return "license" in path.name.lower() and path.suffix.lower() == ".txt"
    if path.parts[0] == "bin":
        return path.suffix.lower() not in (".a", ".lib", ".pdb") and not (
            path.name.lower().startswith("wx") or path.name.lower() == "stackbuilder.exe")
    if path.parts[0] == "lib":
        return path.suffix.lower() not in (".a", ".lib", ".pdb") and path.parts[1] not in ("pgxs", "pkgconfig")
    return path.parts[0] == "share" and path.parts[1] != "doc"

def verify_repository():
    required = [
        "pom.xml", "cus-common/pom.xml", "cus-hardware/pom.xml", "cus-scoring/pom.xml",
        "cus-client/pom.xml", "cus-server/pom.xml",
        "cus-client/src/main/java/ru/cus/client/app/InstalledLauncher.java",
        "cus-client/src/main/java/ru/cus/client/server/BundledPostgres.java",
        "cus-client/src/main/java/ru/cus/client/server/InstallerGuard.java",
        "installer/windows/setup.nsi", "installer/windows/launcher.nsi",
        "installer/windows/chingu.ico", "installer/windows/wizard.bmp",
        "installer/windows/install-ch340.ps1"
    ]
    missing = [name for name in required if not (REPO / name).is_file()]
    if missing:
        raise RuntimeError(
            "Скрипт должен быть внутри полного локального проекта Chingu Umpire System.\n"
            f"Сейчас корень: {REPO}\n"
            "Распакуйте архив изменений поверх корня репозитория (там, где главный pom.xml), "
            "а не в отдельную папку Downloads.\n"
            "Отсутствуют: " + ", ".join(missing))


def explicit_tool(value, label, flag):
    if not value:
        return None
    candidate = Path(value).expanduser()
    if candidate.is_file():
        return str(candidate.resolve())
    found = shutil.which(value)
    if found:
        return found
    raise RuntimeError(f"{label} не найден по пути {value}. Уберите {flag} для автоматического поиска/загрузки.")


def portable_tool(cache, tools, name, url, sha, executable):
    target = tools / name
    binary = target / executable
    if binary.is_file():
        return binary
    archive = acquire(cache, name + ".zip", url, sha)
    staging = tools / (name + ".tmp")
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True)
    extract(archive, staging, lambda p: True)
    if not (staging / executable).is_file():
        raise RuntimeError(f"В архиве {name} не найдена программа {executable}")
    if target.exists():
        shutil.rmtree(target)
    staging.replace(target)
    return binary


def jdk_is_21(home):
    executable = home / "bin" / ("javac.exe" if os.name == "nt" else "javac")
    if not executable.is_file():
        return False
    try:
        version = subprocess.run([str(executable), "-version"], capture_output=True,
                                 text=True, timeout=15, check=True)
        return re.search(r"\bjavac 21(?:[.\s]|$)", version.stdout + version.stderr) is not None
    except (OSError, subprocess.SubprocessError):
        return False


def locate_jdk(explicit, cache, tools):
    if explicit:
        path = explicit.expanduser().resolve()
        if not jdk_is_21(path):
            raise RuntimeError(f"По пути {path} не найден JDK 21 (бинaрный javac версии 21).")
        return path
    candidates = []
    if os.environ.get("JAVA_HOME"):
        candidates.append(Path(os.environ["JAVA_HOME"]))
    path_javac = shutil.which("javac.exe" if os.name == "nt" else "javac")
    if path_javac:
        candidates.append(Path(path_javac).resolve().parent.parent)
    if os.name == "nt":
        candidates.extend(sorted((Path.home() / ".jdks").glob("*"), reverse=True))
        for base in (Path(os.environ.get("ProgramFiles", r"C:\Program Files")),
                     Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)"))):
            for vendor in ("Java", "Eclipse Adoptium", "Microsoft", "Amazon Corretto", "BellSoft", "JetBrains"):
                candidates.extend(sorted((base / vendor).glob("*"), reverse=True))
    for home in candidates:
        if jdk_is_21(home):
            return home.resolve()
    if os.name != "nt":
        raise RuntimeError("JDK 21 не найден. Укажите --java-home <каталог JDK 21>.")
    binary = portable_tool(cache, tools, "jdk-21-win-x64", JDK_URL, JDK_SHA, Path("bin/javac.exe"))
    home = binary.parent.parent
    if not jdk_is_21(home):
        raise RuntimeError("Не удалось запустить загруженный JDK 21.")
    return home


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--maven", help="Path to mvn.cmd / mvn (optional)")
    parser.add_argument("--makensis", help="Path to makensis.exe / makensis (optional)")
    parser.add_argument("--java-home", type=Path, help="Existing JDK 21 directory (optional)")
    parser.add_argument("--build-dir", type=Path, default=HERE / "build")
    parser.add_argument("--skip-maven", action="store_true", help="Use already built Windows-classifier JARs in target/")
    parser.add_argument("--check", action="store_true", help="Prepare/check build tools without compiling the application")
    args = parser.parse_args()
    verify_repository()
    env = os.environ.copy()
    build = args.build_dir.resolve()
    cache = build / "cache"
    tools = build / "tools"
    cache.mkdir(parents=True, exist_ok=True)
    tools.mkdir(parents=True, exist_ok=True)

    # Check explicitly supplied paths before any download.
    args.makensis = explicit_tool(args.makensis, "NSIS", "--makensis")
    args.maven = explicit_tool(args.maven, "Maven", "--maven")
    if not args.makensis:
        args.makensis = shutil.which("makensis.exe" if os.name == "nt" else "makensis")
    if not args.makensis and os.name == "nt":
        for key in ("ProgramFiles(x86)", "ProgramFiles"):
            candidate = Path(os.environ.get(key, r"C:\Program Files (x86)")) / "NSIS" / "makensis.exe"
            if candidate.is_file():
                args.makensis = str(candidate)
                break
        if not args.makensis:
            args.makensis = str(portable_tool(cache, tools, "nsis-3.11", NSIS_URL, NSIS_SHA, Path("makensis.exe")))
    if not args.makensis:
        raise RuntimeError("NSIS не найден. Укажите --makensis <путь к makensis>.")

    if not args.skip_maven:
        java_home = locate_jdk(args.java_home, cache, tools)
        env["JAVA_HOME"] = str(java_home)
        env["PATH"] = str(java_home / "bin") + os.pathsep + env.get("PATH", "")
        args.maven = args.maven or shutil.which("mvn.cmd" if os.name == "nt" else "mvn")
        if not args.maven:
            if os.name != "nt":
                raise RuntimeError("Maven не найден. Укажите --maven <путь к mvn>.")
            args.maven = str(portable_tool(cache, tools, "maven-3.9.9", MAVEN_URL, MAVEN_SHA, Path("bin/mvn.cmd")))
        print(f"JDK 21: {java_home}\nMaven: {args.maven}", flush=True)
        execute(args.maven, "-version", env=env)
    print(f"NSIS: {args.makensis}", flush=True)
    execute(args.makensis, ("/VERSION" if os.name == "nt" else "-VERSION"), cwd=HERE)
    if args.check:
        print("Проверка инструментов успешно завершена. Для сборки запустите скрипт без --check.")
        return

    payload = build / "payload"
    if payload.exists():
        shutil.rmtree(payload)
    payload.mkdir()
    stage_ch340(payload)

    deps = REPO / "cus-client" / "target" / "windows-dependencies"
    if not args.skip_maven:
        if deps.exists():
            shutil.rmtree(deps)
        execute(args.maven, "-B", "-ntp", "-DskipTests", "-Djavafx.platform=win", "clean", "install", env=env)
        execute(args.maven, "-B", "-ntp", "-f", REPO / "cus-client" / "pom.xml",
                "-Djavafx.platform=win", "dependency:copy-dependencies", "-DincludeScope=runtime",
                f"-DoutputDirectory={deps}", env=env)

    (payload / "app").mkdir()
    (payload / "server").mkdir()
    for jar in deps.glob("*.jar"):
        shutil.copy2(jar, payload / "app")
    shutil.copy2(REPO / "cus-client" / "target" / f"cus-client-{MAVEN_VERSION}.jar", payload / "app")
    shutil.copy2(REPO / "cus-server" / "target" / f"cus-server-{MAVEN_VERSION}.jar", payload / "server" / "cus-server.jar")
    for artifact in ("base", "graphics", "controls", "fxml"):
        if not list((payload / "app").glob(f"javafx-{artifact}-*-win.jar")):
            raise RuntimeError("Missing Windows JavaFX dependency: " + artifact)
    if list((payload / "app").glob("javafx-*-linux*.jar")):
        raise RuntimeError("Linux JavaFX dependency present in Windows packaging")
    jre = acquire(cache, "jre-win-x64.zip", JRE_URL, JRE_SHA)
    pg = acquire(cache, "postgresql-win-x64.zip", PG_URL, PG_SHA)
    extract(jre, payload / "runtime", lambda p: True)
    extract(pg, payload / "postgresql", postgres_runtime)

    for item in ("runtime/bin/javaw.exe", "runtime/bin/java.exe",
                 "postgresql/bin/postgres.exe", "postgresql/bin/pg_ctl.exe",
                 "postgresql/bin/initdb.exe", "postgresql/share/postgresql.conf.sample"):
        if not (payload / item).is_file():
            raise RuntimeError("Incomplete payload: " + item)
    prefix = "/" if os.name == "nt" else "-"
    out = build / f"Chingu-Umpire-System-Setup-{VERSION}-x64.exe"
    execute(args.makensis, prefix + "V3", prefix + "DPAYLOAD=" + str(payload), prefix + "DHOST_PATH_SEP=" + os.sep, "launcher.nsi", cwd=HERE)
    driver_command = base64.b64encode((HERE / "install-ch340.ps1").read_text(
        encoding="utf-8").encode("utf-16-le")).decode("ascii")
    execute(args.makensis, prefix + "V3", prefix + "DPAYLOAD=" + str(payload), prefix + "DHOST_PATH_SEP=" + os.sep,
            prefix + "DCH340_DRIVER_COMMAND=" + driver_command,
            prefix + "DOUTPUT=" + str(out), "setup.nsi", cwd=HERE)
    print(f"Installer: {out}\nSHA256: {sha256(out)}", flush=True)

if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, subprocess.SubprocessError, zipfile.BadZipFile) as ex:
        print(f"Ошибка сборки: {ex}", file=sys.stderr)
        sys.exit(1)
