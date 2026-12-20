<p align="center"><img src="docs/icon.png" width="128" alt="WifiWatch icon"></p>

# WifiWatch

Shows who is on your Wi-Fi. WifiWatch finds every device on the network, tells you what each one is, and can let you know when an unknown device joins.

<p align="center">
  <img src="store/screenshots/1.png" width="240">
  <img src="store/screenshots/2.png" width="240">
  <img src="store/screenshots/3.png" width="240">
</p>

## Features
- **Device list**: IP, name, maker, model and type (phone, computer, TV, printer, camera, console, smart home…), found with ping, TCP, mDNS (also asked of each device directly), UPnP/SSDP, NetBIOS, the router's own DNS names, identifying ports and web page titles
- **TP-Link Kasa / Tapo**: model and the name you gave the device
- **Maker from MAC** (about 40 000 makers)
- **Your labels**: rename a device, change its type, mark it as **trusted**
- **Tools for each device**: port scan (56 common ports), ping, traceroute, **Wake-on-LAN**
- **Network map**: the router in the middle, trusted devices in blue, unknown ones in orange
- **Router check**: risky open ports (Telnet, FTP, TR-069, ADB…), UPnP, Wi-Fi encryption, where your DNS goes
- **Interception check**: first hop, router identity, ports, web server and DNS compared with the last check (signs of ARP spoofing)
- **New-device notifications** for the networks you choose, every 15 min to 2 hours, with quiet hours
- **Battery use** under the notification switch: background scans today, average scan time, estimated % per day (measured with the phone's charge counter)
- **Several networks** (home, office…), each recognised by its router
- **Export** to CSV or PDF
- **Error log** in Settings → About, with copy, share and clear
- Greek and English, light / dark theme
- Updates itself from GitHub Releases

## Background work and battery
- Notifications **off** (the default): WifiWatch never runs in the background. It scans only while you use it.
- Notifications **on**: a light scan runs only on the networks you watch, only on Wi-Fi and when the battery is not low. On any other network the run ends at once without scanning.
- The first scan of a newly watched network only records the devices already there. After that you get a notification only for devices never seen before.
- Turning notifications off cancels the background work at once; it is checked again at every app start.

## Limits (Android, no root)
- Android 10+ does not let apps read other devices' MAC addresses, so devices are recognised by name (mDNS, UPnP, NetBIOS). Windows PCs usually give their MAC through NetBIOS. Devices that answer nothing show only their IP.
- The interception check cannot read the ARP table, so it shows warnings, not proof.
- With a VPN on, WifiWatch scans the Wi-Fi under it. If the VPN does not let apps reach the Wi-Fi directly (Aspida routes everything), WifiWatch shows a card: let WifiWatch skip the VPN (in Aspida: Apps → shield next to WifiWatch).

## Xiaomi / HyperOS
For notifications to arrive, turn on **Autostart** and set **Battery saver → No restrictions** (buttons in Settings).

## Download
Get `WifiWatch.apk` from [Releases](https://github.com/polemarxos/Android-WifiWatch/releases). Needs Android 10 or newer.

## Build
```
./gradlew testDebugUnitTest assembleRelease
./gradlew testDebugUnitTest -Pscreenshots --tests LayoutCheck        # GUI check → app/build/layout
./gradlew testDebugUnitTest -Pscreenshots --tests StoreScreenshots   # store/screenshots/1-3.png
```
Kotlin + Jetpack Compose, minSdk 29. Everything stays on the phone (`networks.json` and `debug.log` in the app's files).

More apps: [polemarxos.github.io](https://polemarxos.github.io)
