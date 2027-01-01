# PocketPacket

**Packet radio in your pocket.** An Android app that turns a phone, a DigiRig and a handheld radio
into a complete 1200-baud packet station: a terminal for nodes and BBSes, APRS, and Winlink email.
PocketPacket has its own software modem, PTT control and AX.25 connection handling, so there's no
TNC, no Direwolf and no computer in the chain.

A **Hamer Radio Labs** project, from Bub's Garage.

## Features

- **Monitor**: decodes 1200-baud AX.25 (Bell 202 AFSK) from the radio's audio, with a packet log
  (APRS packets also shown in plain English)
  and an audio level meter that tells you when the radio is too loud or too quiet.
- **Terminal**: connects to nodes, BBSes and stations (`c CALL`, `c CALL via DIGI`), with saved
  stations, saved multi-hop routes through a node network, BBS message sending, and a log of every
  session. Works like a classic packet terminal.
- **APRS**: stations heard with distance and direction, APRS messages with acks and retries, and
  position beacons from the phone's GPS (SmartBeaconing) or a fixed spot. Shows the APRS frequency for
  the country you're in (144.390 in North America, 144.800 in Europe, and so on). Shares positions with
  [APRS2TAK](https://github.com/BubsGarage/APRS2TAK) so they show up in ATAK.
- **Winlink**: radio email through an RMS gateway over packet, or through the Winlink server over
  the internet. Inbox, outbox, reply, forward, secure login. Send photos (shrunk for radio) and
  files as attachments; save attachments you receive to Downloads.
- **Gateway finder**: Winlink packet gateways near you, by GPS or grid square, with frequency, distance,
  direction and last report. Filter by frequency to see one channel. The list is in the app, so it works with no internet; update it when you're
  online.
- **Node finder**: packet nodes, BBSes and mailboxes near you, by GPS or grid square, with frequency, distance
  and direction. Save one or connect to it. The list is in the app, so it works with no internet.
- **Weather by APRS message**: ask WXBOT, WXYO or WXNOW for a forecast or nearby readings over the radio. Needs an
  APRS igate in range that passes replies back to RF.
- **Winlink email by APRS**: send a short message through Winlink's APRS gateway (WLNK-1), and list and read waiting
  mail, when an igate is in range but no packet gateway is. Shows every packet before it goes. Public, and needs replies
  passed back to RF.
- **Move to a new phone**: settings, theme, stations, routes, gateways and (if you choose) Winlink mail in one file.
  Passwords are left out. The format is in [docs/BACKUP-FORMAT.md](docs/BACKUP-FORMAT.md).
- **Stations heard**: who's on the channel, heard direct or via a digi, with node, BBS and RMS
  labels. Tap one to connect. HEARD or `/j` in the terminal.
- **Bluetooth TNC**: use a radio or TNC with Bluetooth KISS (Classic or BLE) instead of the DigiRig,
  including the BTECH UV-PRO.
- Runs in the background with the screen off. 14 colour themes, built-in help and a system check.

## What you need

- An amateur radio licence. PocketPacket transmits, so a call sign is required.
- An Android phone, Android 8.0 or newer, with USB-C (USB host).
- A 2 m (or 70 cm) FM radio. A handheld is fine.
- A [DigiRig Mobile](https://digirig.net) and the audio/PTT cable for your radio. **Or** an
  [AIOC](https://github.com/skuep/AIOC) (All-In-One Cable), which works the same way. **Or** a BTECH
  APRS cable (or similar phone-to-radio audio cable) using the radio's VOX. **Or** a radio or TNC
  with Bluetooth KISS.

Radio settings with a DigiRig: **squelch 0** (fully open) and **VOX off**. PocketPacket keys the
radio through the DigiRig's PTT line.

### Using an AIOC (All-In-One Cable)

Plug the AIOC into the phone and the radio. PocketPacket uses its sound card and keys the radio on
the AIOC's serial port (DTR on, RTS off, as AIOC firmware 1.2+ expects). **RADIO 1 (PTT)** shows
**AIOC DTR** when it's plugged in; allow USB access when Android asks. Radio settings are the same
as a DigiRig: squelch 0, VOX off.

### Using a BTECH UV-PRO as a Bluetooth TNC

1. On the radio, turn on **General Settings → KISS TNC** and leave **Digital Mode** off.
2. Fully close the BTECH UV Programmer app (Force stop). The radio talks to one app at a time.
3. Turn off the radio's own location sharing, and keep the packet frequency on the main channel.
   Otherwise the radio may transmit on the APRS frequency.
4. In PocketPacket: **RADIO 8** → Bluetooth TNC, **RADIO 9** → pick the radio.

### Using a BTECH cable instead of a DigiRig

Users have this working with a BTECH APRS cable, which has no PTT wire, so the radio keys itself:

1. In PocketPacket, set **RADIO 1 (PTT)** to **radio VOX**. Leave **RADIO 8 (Radio link)** on
   DigiRig: with no DigiRig plugged in, the app uses the phone's headset jack (or a USB-C
   headphone adapter).
2. On the radio, turn **VOX on** at a low level (**2** worked) with the shortest VOX delay.
3. Set **squelch low, around 4**, not 0. With a VOX cable, squelch 0 can hold the radio keyed.
4. Raise **RADIO 2 (TX delay)** to about **600 ms** so VOX keys up before the data starts.
5. Use **RADIO 6 (Send test packet)** to check that the radio keys, sends and drops back to receive.

APRS works well this way. Node, BBS and Winlink sessions are slower because VOX holds the radio on
the air briefly after each packet. If one radio stays keyed no matter what, try another: some radios
don't get along with these cables.

## Install

Download the APK from the [latest release](https://github.com/BubsGarage/PocketPacket/releases/latest),
open it on the phone and allow installing from that source. The first time you open PocketPacket,
a setup guide walks you through your call sign, radio link, permissions and battery settings.

### Staying up to date

PocketPacket checks this repo's releases once a day and shows an **UPDATE** banner when a new
version is out (CONFIG 8 checks right away; CONFIG 9 turns the daily check off). Tap it, download
the APK and open it: it installs over the old version and keeps your settings, stations and mail.

You can also let [Obtainium](https://github.com/ImranR98/Obtainium) watch
`https://github.com/BubsGarage/PocketPacket` for you, or click **Watch → Custom → Releases** on
GitHub to get an email for each release.

## Quick start

1. Plug the DigiRig into the phone and the radio. Tune to your local packet node's frequency
   (in North America usually between 145.010 and 145.090).
2. **MONITOR 1** starts the monitor. Allow audio, notifications and, on first transmit, USB access
   (that's PTT).
3. Turn the radio's volume until the AUDIO bar peaks in the GOOD range while packets are heard.
4. **TERMINAL 1**, then type `c` and your node's call or alias, and press Enter.

The HELP section in the app covers everything else: radio setup, the terminal, APRS, Winlink,
Bluetooth TNCs and troubleshooting.

## Build from source

Android Studio (or just the Android SDK and the Gradle wrapper). No third-party libraries.

```
git clone https://github.com/BubsGarage/PocketPacket
cd PocketPacket
echo "sdk.dir=$HOME/Android/Sdk" > local.properties     # where your Android SDK is
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Signed release builds: see [RELEASING.md](RELEASING.md).

## Tests

The radio and protocol code (`core/`) is plain Java and is tested without a phone. `tools/test.sh` runs
everything; or one at a time:

```
javac -d build app/src/main/java/com/bubsgarage/pocketpacket/core/*.java tools/*.java
java -cp build ModemTest       # modem vs noise, tone tilt, de-emphasis, clock drift, overdrive
java -cp build ModemTest x.wav # decode a 16-bit mono WAV recording
java -cp build LinkTest        # AX.25 connected mode vs a simulated node, lossy channel, digipeater
java -cp build LinkTest stress # 200 random sessions at 25% loss
java -cp build SessionTest     # terminal, node tracking, routes, BBS messages
java -cp build KissTest        # KISS framing for Bluetooth TNCs
java -cp build NetRomTest      # NET/ROM NODES and binary frames in the monitor
java -cp build AprsPlainTest   # APRS in plain English: positions, weather, messages, objects
java -cp build HeardTest       # stations heard: direct/via, node/RMS/digi labels, save/load
java -cp build AprsTest        # APRS decode/encode, messaging, SmartBeaconing, over the modem
java -cp build WinlinkTest     # LZHUF, secure login, messages, B2F sessions
java -cp build GatewayTest     # gateway finder: which gateways are kept, distances, the list in the app
java -cp build NodeTest        # node finder: reading the directory, no contact details, distances, the list in the app
java -cp build WxTest          # weather by APRS message: the text sent, and its replies
java -cp build AprsLinkTest    # Winlink email by APRS against a made-up gateway: login, lost packets, stopping
java -cp build BackupTest      # moving to a new phone: what is saved, what is left out, reading it back
java -cp build AprsFreqTest    # the APRS frequency in each part of the world
java -cp build UpdateTest      # GitHub release parsing and version compare
```

## How it's built

| File | What it does |
|---|---|
| `core/AfskDemodulator.java` | Bell 202 demodulator: band-pass filter, 5 slicers, clock recovery |
| `core/HdlcDecoder.java` | NRZI, flags, bit unstuffing, FCS check |
| `core/AfskModulator.java` | Tone generator for transmit |
| `core/Ax25Frame.java` | AX.25 frame parse and encode |
| `core/Ax25Link.java` | AX.25 2.0 connected mode (SABM/UA/DISC/DM, I/RR/RNR/REJ, timers, retries, digis) |
| `core/TermSession.java`, `core/NodeTracker.java`, `core/ScriptRunner.java` | Terminal, where-am-I tracking, routes and BBS messages |
| `core/Kiss.java` | KISS framing |
| `core/NetRom.java` | NET/ROM routing broadcasts and node traffic, for the monitor |
| `core/Aprs.java`, `core/AprsMessenger.java`, `core/AprsStations.java`, `core/SmartBeacon.java` | APRS |
| `core/Lzhuf.java`, `core/WlMessage.java`, `core/WlMailbox.java`, `core/B2fSession.java` | Winlink |
| `core/AprsRegions.java` | The APRS frequency by country or position |
| `core/GatewayList.java`, `tools/MakeGateways.java` | The Winlink gateway list: filter, distances, update; and the tool that makes the copy in the app |
| `core/NodeList.java`, `tools/MakeNodes.java` | The packet node list, and the tool that makes the copy in the app |
| `core/WxRequest.java` | Weather by APRS message: the services and what to send them |
| `core/AprsLink.java` | Winlink email by APRS: the packets, the login, and waiting for Winlink's confirmation |
| `core/HrlBackup.java`, `core/BackupKeys.java` | The backup file the HRL apps share, and which PocketPacket settings go in it |
| `PacketMonitor.java` | The station: audio in, frames, link, APRS, Winlink hand-off |
| `Transmitter.java`, `UsbPtt.java` | Carrier sense, audio out, USB PTT: DigiRig (CP2102 RTS) and AIOC (CDC DTR), no library |
| `BtTnc.java` | Bluetooth KISS TNCs (Classic SPP and BLE) |
| `AprsEngine.java`, `WinlinkEngine.java` | GPS beacons and APRS2TAK sharing; Winlink over radio or internet |
| `MainActivity.java`, `HelpText.java` | All screens and help pages, drawn on the HRL character grid |
| `HrlTheme.java`, `TermView.java`, `Logos.java` | The HRL Android UI kit |

## Rules of the road

PocketPacket transmits on amateur frequencies, so you're responsible for operating legally: use
your own call sign, keep beacons and traffic sensible, and follow your local band plan. Winlink is
amateur radio too: no business messages and no encryption, and anything you send can be read by
monitoring stations.

## Credits and licence

PocketPacket is released under the [MIT licence](LICENSE). The Hamer Radio Labs and HRL names and
logos are not covered by the licence; see LICENSE.

- Winlink protocol and LZHUF compression ported from [wl2k-go](https://github.com/la5nta/wl2k-go),
  the library behind Pat, by Martin Hebnes Pedersen LA5NTA (MIT).
- Winlink gateway list published by [Pat](https://github.com/la5nta/pat), by Martin Hebnes Pedersen
  LA5NTA (MIT). The data comes from the Winlink system.
- Packet node list: the Nationwide Amateur Radio Packet Directory, compiled by Prof. Chris Lance WW2BSA
  ([ww2bsa.org](http://www.ww2bsa.org)). `nodes.txt` is **not** covered by the MIT licence.
- Weather services PocketPacket can send messages to: [WXBOT](https://sites.google.com/site/ki6wjp/wxbot) by Martin
  Nile KI6WJP, [WXYO](http://www.aprs.ro/doc/WxYo.php) by Florin YO8SDE, and
  [WXNOW](https://www.aprslive.com/wxnow) by the APRSD project.
- Email by APRS uses [APRSLink](https://winlink.org/APRSLink), a service of the Winlink system. PocketPacket only sends
  it messages.
- lzhuf.c by Haruhiko Okumura, Haruyasu Yoshizaki and Kenji Rikitake.
- DejaVu Sans Mono font.

Full notices: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). PocketPacket is not affiliated with
the Winlink Development Team or ARSFI.
