# D878 CFW

Bluetooth memory programming, APRS, and an optional handheld waterfall for the AnyTone AT-D878UV / AT-D878UVII.

[Open the web flasher](https://mcdaniel67.github.io/d878-cfw/#flash-radio) · [Download D878 Remote v1.6](https://mcdaniel67.github.io/d878-cfw/d878-remote.apk) · [Watch the full demo](https://mcdaniel67.github.io/d878-cfw/#demos)

D878 Remote can browse, create, clone, edit and delete saved memories over Bluetooth. It also shows APRS
stations on a map and can beacon from the phone’s GPS through the radio. The [firmware mods](https://github.com/mcdaniel67/anytone878_kitchen/tree/work)
add the Bluetooth programming link, KISS TNC, waterfall, and scan and knob improvements. The web flasher
builds a patched image from your own official V4.00 firmware.

## Demos

| Nearby repeater | Manual FM repeater | Clone and delete |
| --- | --- | --- |
| <img src="site/demo/nearby-repeater.gif" width="210" alt="A sample repeater fills in the form, then the radio verifies the real Bluetooth write"> | <img src="site/demo/manual-repeater.gif" width="210" alt="Entering an FM repeater by hand and saving it over Bluetooth"> | <img src="site/demo/clone-and-delete.gif" width="210" alt="Cloning and deleting saved radio memories through the Android app"> |
| Sample data, live Bluetooth write | Works without a subscription | Live on the AT-D878UVII Plus |

The Nearby picker uses the installed RepeaterBook app and an active RepeaterBook Connect subscription in
the same Android profile. Its demo uses a synthetic entry and a real radio write. The manual editor works
without RepeaterBook. [RepeaterBook Connect documentation](https://github.com/zbm2/RepeaterBookConnect)

## Install

1. **Flash the radio** from the web flasher, **https://mcdaniel67.github.io/d878-cfw/** (the `site/`
   folder): drop in AnyTone's official V4.00 firmware zip, tick the features you want, and the page
   patches it in your browser and flashes it over USB. You need a Chromium browser (Chrome, Edge or
   Brave) on a computer. A stock radio goes through bootloader mode once (power on holding PTT + PF3);
   after that, updates need no buttons. The page shows an 8-character
   **radio code** (like `K7QM-3XRP`): keep it, the app needs it.
2. **Install D878 Remote** on Android 13 or newer. Turn on Bluetooth on the radio. In the app, open
   **Settings → Scan**, pick `ELET_AGHF_LE…`, and enter the radio code.
3. **Choose the radio mode.** Keep **TNC Mode off** for memory programming. Turn **TNC Mode on** for
   APRS and remote keys. Enable **BLE TX** on the handset to beacon from the app.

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
- **Waterfall.** The optional waterfall shows the receiver spectrum on the handheld. Open **Waterfall**
  from its main menu.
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
model and per combination of optional mods (`knobmenu`, `scanstay`, `scope`, `tnc`; `selfflash` is in all of them),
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
