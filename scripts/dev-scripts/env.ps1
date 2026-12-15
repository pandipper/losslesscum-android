# Set the local Android build environment for this repository.
# Usage:  . .\scripts\dev-scripts\env.ps1
# These values are machine-specific and are intentionally not persisted to the
# user or system environment; set them in each PowerShell session instead.

$env:JAVA_HOME = 'D:\Android\jdk\jdk-21.0.13.1+2'
$env:ANDROID_HOME = 'D:\Android\sdk'
$env:ANDROID_SDK_ROOT = 'D:\Android\sdk'
$env:GRADLE_USER_HOME = 'D:\Android\gradle-home'
$env:PATH = "$env:JAVA_HOME\bin;D:\Android\sdk\platform-tools;$env:PATH"
