from pathlib import Path
import re, subprocess, sys
root=Path(__file__).resolve().parent
jdk=Path(sys.argv[1])/"bin"
out=root.parent/"build"/"jdk8-stability"
out.mkdir(parents=True, exist_ok=True)
sources=[]
for case, snippet in re.findall(r"public void (test\w+)\([^)]*\)[^{]*\{(.*?)(?=\n    \})",(root/"StabilityTest.java").read_text(),re.S):
    for code in re.findall('src\\("""(.*?)"""',snippet,re.S):
        p=out/case/"Case.java"
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text("package "+case+";\n"+code)
        sources.append(p)
    for code in re.findall('src\\("([^"]+)"\\);',snippet):
        p=out/case/"Case.java"
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text("package "+case+";\n"+code)
        sources.append(p)
    for name,code in re.findall('addFileToProject\\("([^"]+)","([^"]+)"',snippet):
        p=out/case/name
        p.parent.mkdir(parents=True,exist_ok=True)
        code=re.sub(r"(?<![\w.])([ab])\.",case+r".\1.",code)
        p.write_text(code.replace("package ", "package "+case+".",1))
        sources.append(p)
subprocess.run([jdk/"javac.exe","-version"],check=True)
subprocess.run([jdk/"javac.exe","-encoding","UTF-8","-d",out,*sources],check=True)
print("JDK8 cases",len(set(p.relative_to(out).parts[0] for p in sources)),"files",len(sources))
