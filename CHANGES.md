# Changes

## 1.3.1
- No more devices listed twice: a device is recognised by any of its names or its MAC, and entries saved twice by older versions are joined into one (your names and trusted marks are kept)
- Android phones change their network name (Android_XXXX) from time to time; that name no longer counts as a new device, and the phone is shown as an Android phone

## 1.3.0
- Full list of about 40 000 makers from the MAC address
- TP-Link Kasa and Tapo devices are found with their model and the name you gave them in the app
- Devices with a TP-Link certificate are shown as TP-Link smart-home devices

## 1.2.0
- Reads the certificate of devices that only answer on HTTPS: it often names the maker or model
- Reads the login name of web pages (cameras and printers put their model there) and follows a redirect on the same device
- Asks Windows PCs for their name and MAC again when file sharing is open
- Maker found from web pages and certificates (FRITZ!Box, Synology, Philips Hue, Hikvision and about 90 more)
- Devices that answer only ping, with no name anywhere, are shown as "probably phone": usually a phone or tablet saving power

## 1.1.1
- The error log now lists what every device answered during a scan (router name, mDNS, NetBIOS, UPnP, ports, web page), so unknown devices can be recognised in a later version

## 1.1.0
- Recognises many more devices: asks the router for the names it gave them, asks each device directly over mDNS, checks the ports that tell what a device is, and reads the title of its web page
- Better guesses for phones, TVs, cameras, smart-home devices and computers
- Open ports found during the scan are shown in the device details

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
