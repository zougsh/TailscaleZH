TailscaleZH 1.0.1 - Optional backend bundle (NOT the public wrapper installer)
============================================================================

The normal public release installs the Chinese manager only. Use build.bat
installer from the project root to build that installer without Inno Setup.
It reuses an installed official Tailscale service and never deletes it.

bundle.ps1 is an optional service-bundle tool for controlled deployments.
It is NOT part of the 1.0.1 public executable release and must not be used
without corresponding original distribution licenses for official binaries.

Build: packaging\build-portable.bat
Requires signed official tailscale.exe, tailscaled.exe and wintun.dll,
matching version and original license texts. It refuses missing licenses.
Output: parent dist\TailscaleZH-1.0.1-backend-<backend-version>.zip

Installation requires Administrator. Existing Tailscale services are never
replaced. Uninstall requires exact service path plus the ownership marker.
ProgramData identity is retained. No unrelated process is terminated.
Failures leave the installation incomplete and report an error.

Control server: preserve an existing network; default to official Tailscale
for new devices; optional config.json may specify Headscale. Never include
personal configuration, auth keys or node state in a distributed bundle.

Safe tests: powershell -NoProfile -File packaging\bundle.tests.ps1
Cold service installation needs an isolated Windows VM, not a live VPN.

Copyright (c) 2026 1TaxChina. Original project code: MIT.
Third-party binaries keep their original licenses and trademarks.
