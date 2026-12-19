"""Run the Gradle wrapper with a caller-supplied JDK and local Gradle caches.

Set SWEEPERMAID_JAVA_HOME (preferred) or JAVA_HOME to a JDK 25 installation.
The project pins a Java 25 toolchain in gradle/gradle-daemon-jvm.properties.
"""

import os
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA_HOME = (os.environ.get("SWEEPERMAID_JAVA_HOME") or os.environ.get("JAVA_HOME") or "").strip()
GRADLE_USER_HOME = os.environ.get("GRADLE_USER_HOME") or os.path.join(ROOT, ".gradle-home")

if not JAVA_HOME or not os.path.isdir(JAVA_HOME):
    raise SystemExit("Set SWEEPERMAID_JAVA_HOME or JAVA_HOME to a JDK 25 installation before building.")

env = os.environ.copy()
env["JAVA_HOME"] = JAVA_HOME
env["GRADLE_USER_HOME"] = GRADLE_USER_HOME
env["VERSION"] = "1.2.1-gtnh"
env["PATH"] = os.path.join(JAVA_HOME, "bin") + os.pathsep + env.get("PATH", "")

wrapper = "gradlew.bat" if os.name == "nt" else "gradlew"
args = [os.path.join(ROOT, wrapper), "--no-daemon", "--console=plain"] + sys.argv[1:]
print("RUN:", " ".join(args), flush=True)
raise SystemExit(subprocess.call(args, cwd=ROOT, env=env))
