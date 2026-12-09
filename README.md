# D878 CFW

## Human Description

Here's a basic web installer to add some "nice to haves" to the Anytone 878. I've directly tested in on my UVII+ and it's worked pretty well. Scanning is just a simple quality of life patch and the APRS app is the cool part.

It's a clean, modern android app which pairs directly with your radio (keyed to your firmware!) to enable APRS. When the radio is in TNC mode, your phone can automatically reconnect and interact with the 878 totally wirelessly with bluetooth.

I'd like to build some more advanced functionality, including porting the waterfall (UVII's memory needs optimization) and other setting management. For now, this is a nice start.

## Agentic Readme

Bluetooth APRS and a phone remote for the AnyTone AT-D878UV / AT-D878UVII.

The D878's APRS/Bluetooth board can talk BLE, but stock firmware only uses it for headsets and a PTT
button. D878 CFW is two pieces that fix that:

- **Firmware mods** (built from [anytone878_kitchen](https://github.com/madcamel/anytone878_kitchen); these mods
  are on [this fork's `work` branch](https://github.com/mcdaniel67/anytone878_kitchen/tree/work) until upstreamed)
  that turn the board's BLE link into a KISS TNC and a small remote-control channel, plus two small
  quality-of-life fixes (scan stays put, knob scrolls menus).
- **An Android app, D878 Remote,** that uses it: a live APRS map and station list, beaconing from the phone's GPS,
  and the radio's channel, frequency, S-meter, knob and keys on your phone.

<p align="center">
  <img src="site/img/radio.webp" width="220" alt="Radio screen">
  <img src="site/img/map.webp" width="220" alt="Map">
  <img src="site/img/aprs.webp" width="220" alt="Heard list">
</p>

## Install

1. **Flash the radio** from the web flasher, **https://mcdaniel67.github.io/d878-cfw/** (the `site/`
   folder): drop in AnyTone's official V4.00 firmware zip, tick the features you want, and the page
   patches it in your browser and flashes it over USB. You need a Chromium browser (Chrome, Edge or
   Brave) on a computer. A stock radio goes through bootloader mode once (power on holding PTT + PF3);
   after that, updates need no buttons. The page shows an 8-character
   **radio code** (like `K7QM-3XRP`): keep it, the app needs it.
2. **Install the app** (`site/d878-remote.apk`, Android 13+). On the radio, turn on Bluetooth and
   **TNC Mode** (last row of the main menu). In the app go to Settings → Scan, pick
   `ELET_AGHF_LE…`, and type the radio code under Settings → Radio code.

The page never serves AnyTone's firmware. It applies patches to the file you supply, which must be the
unmodified official V4.00 release (it checks the SHA-256). Your radio keeps its stock band plan.

## What works

- **APRS both ways over BLE.** Received packets show up on the map (uncompressed and Mic-E positions)
  and in the heard list. Beacons go out through the radio on its current channel. It must be an analog
  simplex channel. With firmware v7+, enable **BLE TX** on the handset to transmit. The matching app
  reports whether the radio queued, refused, or completed the beacon.
- **Remote head.** The phone shows channel names, frequencies, TX/RX, squelch and RSSI, and works the
  knob and keys (never PTT). It needs the radio code.
- **Saved memories.** With v8 firmware, browse and search the radio's zones and channels from the
  phone, including programmed DMR contacts, color code and time slot. Tap a memory to select it on
  the main side while the radio is in memory mode with TNC Mode off.
- **Program a saved DMR memory.** With v9 firmware, select a DMR memory and review a change to its
  color code, time slot, or transmit talkgroup in the app. The radio reads back the saved record
  before reporting success.
- **Bluetooth memory editor.** With v10 firmware and TNC Mode off, open **Radio → Browse memories**
  and tap **Edit** beside a saved FM or DMR memory. Change its label, receive or transmit frequency,
  power, receive-only setting, or the v9 DMR fields. A write uses the radio's configured band plan
  and reads the stored record back before reporting success. Editing a memory in another zone keeps
  the handheld on its current channel.
- **Bluetooth radio settings.** With v10 firmware, **Browse memories → Edit radio settings** stages
  changes to the handheld's display, brightness, backlight, key and startup tones, automatic key
  lock, auto power off, and transmit timeout.
- **Bluetooth zone and list editor.** With v11 firmware, open **Edit zone**, **Scan lists**, or
  **Receive groups** from the memory browser. Rename an existing list or stage member additions,
  removals, and moves. Pick memories from saved zones or find a receive-group member by its
  saved talkgroup number. Review the batch before writing and checking it on the radio.
- **New memories and nearby FM repeaters.** With v12 firmware and app v1.6, open a zone and tap **+**
  to create a simplex channel or a repeater with an offset and transmit CTCSS. **Nearby repeaters**
  loads compatible FM results from the installed RepeaterBook app and fills in the editor. It works
  offline when RepeaterBook has downloaded that area and your Connect subscription is active.
  Open a saved memory’s editor to clone it or delete it. Deletion requires an inactive zone with
  another member and a channel with no other zone, scan-list or APRS references.
- **Any BLE KISS client.** The APRS side is plain KISS on service `FFE1` (write `FFE3`, notify `FFE2`),
  so other apps can use it too. Keep each write under 100 bytes.
- **Scan stays put.** Stopping a channel scan keeps the channel that had activity (the `scanstay` mod).
  A scan-list channel that's in no zone can't be kept (memory mode only sits on zone members), so stopping
  on one of those goes back the stock way.
- **Knob scrolls menus.** The channel knob works the menu and pick lists like Up/Down (the `knobmenu` mod).
- **Pick and choose.** The web flasher has a checkbox per feature. `selfflash` (buttonless updates) is
  always in.

## Limits

- One BLE connection at a time. The radio's Bluetooth range is a few rooms.
- TNC mode turns dual watch off and makes the main channel analog. Turning it off puts both back.
- Firmware v7+ gates standard BLE KISS transmissions on the handset's **BLE TX** switch. Earlier
  firmware allows them as soon as TNC Mode is on. The remote-control login sends the code-derived
  key over BLE once per connection.
- Tested on an AT-D878UVII Plus. The AT-D878UV builds from the same code and passes the same emulation
  tests, but nobody has run it on a real radio yet. Both web flasher paths (bootloader and buttonless)
  are hardware-tested on the UVII.

## Building

**App:** JDK 21 and the Android SDK, then `./gradlew assembleDebug` (`testDebugUnitTest` for the tests). Release builds are signed with a
key read from `~/.config/d878-cfw/release.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`). Without it, release builds come out unsigned. `tools/make_icon.py` regenerates the icons.

**Patch sets** (`site/patchsets.json`) come from the kitchen (the fork's `work` branch, above), one per
model and per combination of optional mods (`knobmenu`, `scanstay`, `tnc`; `selfflash` is in all of them),
so the page's checkboxes pick a build that ran the kitchen's emulation tests as-is. They contain only the
bytes the mods change or add, with no AnyTone code. With the kitchen checked out next to this repo (or
`KITCHEN=/path`):

```
tools/build_patchsets.sh
```

`--region 0` means the stock band plan. The band unlock stays a build-it-yourself kitchen feature and
is never in the public patch sets.

**Site:** static files, nothing to build. Serve `site/` from any web server. Web Serial needs
`https://` or `localhost`.

## How it works

- Firmware side: the kitchen's `tnc` mod. BLE framing, the remote protocol and its login are in the
  kitchen's `docs/remote.md` and `docs/aprs.md` ("BLE data pipe"). The flashing protocols are in its
  `tools/flash.py` and `tools/selfflash.py`, ported to JavaScript in `site/flasher.js`.
- App side: `RadioLink.kt` (BLE, MTU, write queue, reconnect), `AppState.kt` (session, liveness,
  beaconing), `Kiss.kt` and `Aprs.kt` (framing, Mic-E, beacon encoding).
  `RadioService.kt` is a foreground service that keeps the link, the heard list and timed beacons
  running with the screen off. `TripLog.kt` writes a per-day CSV (raw RSSI, squelch, packets,
  connection changes) for checking a drive afterwards:
  `adb pull /sdcard/Android/data/com.ni7o.d878/files/logs/`.

## Credits and licence

MIT, see `LICENSE`. Built on [anytone878_kitchen](https://github.com/madcamel/anytone878_kitchen)
(MIT). Map © OpenStreetMap contributors via [osmdroid](https://github.com/osmdroid/osmdroid)
(Apache-2.0). Site headings use Caveat (SIL OFL, `site/fonts/OFL.txt`). Not affiliated with or
endorsed by AnyTone / Qixiang. No warranty. Transmitting needs an amateur licence.

73 de NI7O
