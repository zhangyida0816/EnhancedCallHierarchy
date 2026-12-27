"""Run with Python 3.9+ after Gradle buildPlugin. No Git metadata or local SDK is needed."""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import re
from xml.etree import ElementTree
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED


ROOT = Path(__file__).resolve().parents[1]
NAME = "EnhancedCallHierarchy"
DIST = ROOT / "build/distributions"
VERSION = re.search(r'^version = "([0-9.]+)"$', (ROOT / "build.gradle.kts").read_text("utf-8"), re.M)[1]
PLUGIN = DIST / f"{NAME}-{VERSION}.zip"
SOURCE = DIST / f"{NAME}-{VERSION}-source.zip"


def require(value, message):
    if not value:
        raise ValueError(message)


def verify_binary():
    with ZipFile(PLUGIN) as dist:
        require(dist.testzip() is None, "Invalid plugin ZIP")
        jar_name = f"{NAME}/lib/{NAME}-{VERSION}.jar"
        require([e.filename for e in dist.infolist() if not e.is_dir()] == [jar_name], "Unexpected ZIP contents")
        data = dist.read(jar_name)
    with ZipFile(BytesIO(data)) as jar:
        require(jar.testzip() is None, "Invalid plugin JAR")
        xml = ElementTree.fromstring(jar.read("META-INF/plugin.xml"))
        require(xml.findtext("id") == "local.enhanced.call.hierarchy", "Plugin ID mismatch")
        require(xml.findtext("version") == VERSION, "Plugin version mismatch")
        require(xml.find("idea-version").attrib == {"since-build": "242", "until-build": "242.*"}, "Build range changed")
        require(any(e.text == "com.intellij.java" for e in xml.findall("depends")), "Java dependency missing")
        require(xml.find("actions") is None, "Unexpected action registration")
        classes = {n: jar.read(n) for n in jar.namelist() if n.endswith(".class")}
        compiled = ROOT / "build/classes/java/main"
        local = {p.relative_to(compiled).as_posix(): p.read_bytes() for p in compiled.rglob("*.class")}
        require(classes and classes == local, "Packaged classes differ from Gradle output")
        resources = ROOT / "src/main/resources"
        for p in (resources / "messages").glob("*.properties"):
            require(p.read_bytes() == jar.read(p.relative_to(resources).as_posix()), f"Message mismatch in {p.name}")
        for name in ("LICENSE", "NOTICE.txt", "THIRD_PARTY_NOTICES.md"):
            require((ROOT / name).read_bytes() == jar.read("META-INF/" + name), f"License/notice mismatch in {name}")
        icon = resources / "META-INF/pluginIcon.svg"
        require(icon.read_bytes() == jar.read("META-INF/pluginIcon.svg"), "Marketplace icon mismatch")
        print(f"Verified {len(classes)} classes and {jar_name}")


def make_source():
    paths = set(""".gitattributes .gitignore build.gradle.kts settings.gradle.kts gradle.properties
        gradlew gradlew.bat gradle/NOTICE gradle/wrapper/gradle-wrapper.jar gradle/wrapper/gradle-wrapper.properties
        README.md DESIGN.md TEST_REPORT.md LICENSE NOTICE.txt LICENSE-APACHE-2.0.txt THIRD_PARTY_NOTICES.md""".split())
    for folder in ("src", "tools", "review-1.0.1", "review-1.0.2", "review-1.0.3"):
        for p in (ROOT / folder).rglob("*"):
            if not p.is_file() or p.suffix not in {".java", ".properties", ".xml", ".py", ".ps1", ".md", ".txt", ".csv", ".svg"}:
                continue
            rel = p.relative_to(ROOT)
            require(not any(x.startswith(".") for x in rel.parts), f"Unexpected hidden path {rel}")
            paths.add(rel.as_posix())
    with ZipFile(SOURCE, "w") as out:
        for name in sorted(paths):
            p = ROOT / name
            require(p.resolve().is_relative_to(ROOT) and not p.is_symlink(), f"Unsafe source path {name}")
            info = ZipInfo(f"{NAME}/{name}", (2000, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = (0o100755 if name == "gradlew" else 0o100644) << 16
            out.writestr(info, p.read_bytes(), compress_type=ZIP_DEFLATED, compresslevel=9)
    with ZipFile(SOURCE) as src:
        require(src.testzip() is None and len(src.infolist()) == len(paths), "Source CRC or file count mismatch")
        for name in paths:
            require(src.read(f"{NAME}/{name}") == (ROOT / name).read_bytes(), f"Mismatch in {name}")
    print(f"Verified all {len(paths)} source archive files")


if __name__ == "__main__":
    verify_binary()
    make_source()
    for archive in (PLUGIN, SOURCE):
        line = f"{sha256(archive.read_bytes()).hexdigest()}  {archive.name}"
        archive.with_suffix(".zip.sha256").write_bytes((line + "\n").encode("ascii"))
        print(line)
