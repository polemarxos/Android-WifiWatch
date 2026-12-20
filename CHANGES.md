# Changes

## 1.0.2
- When a VPN (such as Aspida) does not let WifiWatch reach the Wi-Fi, the scan no longer stops: it carries on as far as the VPN allows
- A card on the Devices screen explains it and opens Aspida (or the VPN settings) so you can let WifiWatch skip the VPN

## 1.0.1
- Works with a VPN on (e.g. Aspida/WireGuard): the scan now uses the real Wi-Fi under the VPN instead of the tunnel, which showed as "Wi-Fi 0.0.0.0" with only two devices
- Ping and traceroute go out through the Wi-Fi as well
- The wrong "Wi-Fi 0.0.0.0" network saved by 1.0.0 is removed

## 1.0.0
- First version: finds every device on your Wi-Fi, with type, maker and model where the device tells them
- Name devices, set their type and mark the ones you trust
- Port scan, ping, traceroute and Wake-on-LAN for each device
- Network map, router check and interception check
- Optional notifications when an unknown device joins a network you watch; with them off nothing runs in the background
- Battery use shown under the notification switch
- Several networks, CSV and PDF export, error log, Greek and English
