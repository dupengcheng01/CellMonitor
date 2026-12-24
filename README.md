# CellMonitor

Android LTE/NR signal floating monitor. Package: `com.example.cellmonitor`.

## Features
- Compact draggable overlay: RSRP, SINR, PCI, EARFCN / NR-ARFCN.
- 1-second polling request loop; actual modem update cadence is controlled by Android/OEM.
- Airplane mode, missing permission, no service, missing SIM, callback errors and unavailable fields are handled as `N/A` rather than fatal errors.
- Read-only telephony access; does not change radio/network settings or interfere intentionally with other measurement apps.

## Build with GitHub Actions
1. Create a GitHub repository, for example `CellMonitor`.
2. Upload/push the contents of this folder to its `main` branch.
3. Open **Actions → Build CellMonitor APK → Run workflow** (or push to `main`).
4. Download the `CellMonitor-debug` artifact from the completed workflow run.

## Install and permissions
Install the debug APK, open CellMonitor, grant Phone and Precise Location permissions, then allow **Display over other apps**. Tap **开启信号悬浮窗**. Android 13+ may also request notification permission.

For Android 12+, enable system Location if cell identity fields are unavailable. Some vendors/carriers restrict RSRP/SINR/PCI/channel fields or throttle cell-info requests. NR NSA deployments may expose LTE as the registered anchor cell; this first version reports the registered LTE or NR cell returned by Android and does not infer a separate NR secondary cell.

## Compatibility note
The app uses its own package, overlay window, and read-only public telephony APIs. It does not hook, inject into, or modify WalkTour or Cellular Pro. Simultaneous overlay display depends on OEM overlay policy; simultaneous access to fresh modem measurements depends on Android/vendor modem behavior and cannot be guaranteed on every handset.
