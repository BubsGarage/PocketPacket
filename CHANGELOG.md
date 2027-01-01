# Changelog

## 2.4.0
- Winlink email by APRS: WINLINK 0, Email by APRS. Send a short text message through Winlink's APRS gateway, WLNK-1,
  when you can reach an igate but no packet gateway. Write a new one or pick one from the Outbox. PocketPacket shows
  every packet first and sends when you tap. It's marked sent only when Winlink confirms it.
- List and read your waiting Winlink mail the same way.
- Your Winlink password is never sent. This kind of mail is public, needs an igate in range, and needs replies passed
  back to RF.
- Move to a new phone: the last item in CONFIG. Saves your settings, theme, stations, routes and gateways to one file,
  and restores them on another phone. Winlink mail is included only if you turn that on. Passwords are left out.
- Before a restore you see what's in the file, and choose between adding what's missing and replacing what's there.
- APRS messages you stop now say "stopped".
- The release script names the GitHub repo itself, so gh doesn't need a default one.

## 2.3.0
- Main screen: a big OPEN TERMINAL button near the top. It starts the monitor too, if it's off. In APRS mode the
  button opens your messages.
- Main screen: tap a section's title to fold it up or open it. CONFIG, RADIO and HELP start folded, so there's much
  less to scroll past. PocketPacket remembers which ones you keep open.
- Going back to the main screen returns to where you were instead of jumping to the top.

## 2.2.0
- Works with PocketCommander, the HRL widget app: turn the radio on and off, switch between packet and APRS, send a
  beacon and see who was heard, from the Home Screen.
- After switching modes from the widget, PocketPacket sends nothing on its own until you confirm the radio is on the
  new frequency.

## 2.1.0
- Weather by APRS message: APRS 2, Weather request. Pick WXBOT (US forecasts), WXYO (worldwide) or WXNOW
  (weather stations nearest you), a place and what you want. PocketPacket shows the exact message and sends it
  when you tap. The answers show up with the request. Needs an igate in range that passes replies back to RF.
- Find packet nodes near you: Saved stations, Find nodes near me. Nodes, BBSes and mailboxes, nearest first, by
  GPS or grid square, with frequency, distance, direction and a frequency filter. Works with no internet. Tap one
  to save it, or to connect: PocketPacket shows the frequency and waits until you say the radio is set.
- The node list is the Nationwide Amateur Radio Packet Directory by Chris Lance WW2BSA.
- Fixed: an APRS message that used the same number as another one within 30 minutes was acked but never shown.
- Fixed: APRS message numbers started at 1 again each time the app started, so another station could take a new
  message for a repeat.

## 2.0.4
- Automatic UV-Pro tuning is taken out: it didn't work reliably. PocketPacket works like 1.10 again, and a
  UV-Pro is used as a Bluetooth KISS TNC as before.
- The gateway finder, its frequency filter and the APRS frequency by region stay. Before a gateway call,
  PocketPacket shows the frequency and waits until you say the radio is set.

## 2.0.3
- UV-Pro: packet and tuning now share one Bluetooth LE connection when the radio allows it. Packet no longer has
  to stop for tuning, and PocketPacket notices if the radio is moved or takes a packet without transmitting it.
- Fixes "couldn't turn on the radio's answers (status 133)": two Bluetooth steps could overlap. A refused step
  is now tried again too.
- The tuning log shows which way the radio was connected and what services it offers.

## 2.0.2
- UV-Pro tuning now switches the radio to a saved channel instead of a typed-in frequency, because the radio
  doesn't transmit packets on a typed-in one. It looks for a channel on the right frequency (FM, simplex, no
  tone) in the current group, then in groups it has seen. If there's none, it saves one in an empty spot and
  that one stays. Channels you have are never changed.
- Afterwards the group, channel, dual watch and scan go back. If you changed the channel yourself, the radio
  is left alone. Anything 2.0 left on the radio is undone the next time it connects.
- The tuning link is tried up to three times, and found the way PocketRepeater does it.
- Tuning log: every step and what the radio said. Share it from the pop-up when tuning fails, or from Help,
  Bluetooth TNC radios.

## 2.0.1
- UV-Pro tuning: fixes "PocketPacket couldn't tune it: the radio didn't answer in time". The radio doesn't take
  the tuning link while its packet link is open, so PocketPacket now lets go of packet for a few seconds, sets
  and checks the frequency, and brings packet back before it transmits.
- Because of that, PocketPacket can't see a channel change on the radio during a session. The pop-up says so.
- If tuning still fails, the message says how far it got.

## 2.0
- Automatic tuning for the BTECH UV-Pro over Bluetooth. Pick a Winlink gateway or a saved station and
  PocketPacket offers to put the radio on its frequency. It shows what will change and asks first.
- Nothing is transmitted until the radio reads back the right frequency. It keeps checking during the
  session, and stops transmitting if the radio is moved.
- Your saved channels are never changed: it uses the radio's own "any frequency" mode. The radio goes back
  how it was a minute after you're done, when the monitor stops, or, if the connection dropped, as soon as
  you connect again.
- APRS mode: offers to tune the UV-Pro to your region's APRS frequency, and holds beacons until it's there.
- A saved station or gateway with no frequency in its note is asked for once.
- Other radios: PocketPacket shows the frequency to set by hand, as before.

## 1.10
- APRS frequency by region: PocketPacket now shows the APRS frequency for where you are (144.390 in North
  America, 144.800 in Europe, 145.175 in Australia and so on) instead of always 144.390. It goes by the
  mobile network's country, or your position when there's no network, and tells you if it changes while
  you travel. APRS 1, APRS frequency picks one by hand.
- Find a gateway: Filter by frequency. Tap one of the frequencies in use within 100 miles (with how many
  gateways are on it) or type your own, and only those gateways are listed, nearest first.

## 1.9
- Find a Winlink gateway: WINLINK 7, Find gateways near me. Lists the packet gateways PocketPacket can
  call, nearest first, from the phone's GPS or a grid square you type, with frequency, distance, direction
  and when each was last reported.
- Works with no internet: the list is in the app, with its date shown. Update the list gets the newest
  published one when you're online.
- Tap a gateway to save it to your gateways (its frequency goes in the note) or to connect. Before
  connecting, PocketPacket shows the frequency and waits until you say the radio is set.
- With no gateway set, WINLINK 5 now opens the gateways page, where you can find one or add your own.

## 1.8.1
- GPS: PocketPacket now asks every location source on its own, including Android's fused location (the
  one Google Maps uses). Before, a phone set to "approximate" location only, or one where GPS couldn't
  be asked, never got a position and kept saying "No GPS fix yet".
- CHECKS shows "approximate only" when the phone gives PocketPacket rough location, with a note to allow
  Precise for GPS beacons.

## 1.8
- APRS in plain English: in the packet log and the terminal monitor, each APRS packet gets a line
  under the raw text, like "» Car · 33.08317 -117.21450 · 4.1 mi SW · 37 mph SE · "Monitoring
  146.730"". Covers positions (Mic-E too), objects and items, weather, status, messages and acks.
- Winlink: send photos and files. ATTACH PHOTO shrinks a picture for radio first (Small 640 px,
  Medium 1024 px or Large 1600 px, turned upright); ATTACH FILE sends any file up to 2 MB as it is.
  The message window shows the total size and about how long it takes by radio, and warns over
  120 KB. Editing an outbox message or forwarding one keeps its attachments.

## 1.7
- Autocorrect in the terminal, for chatting: CONFIG 0, the ABC quick key (while connected) or /ac
  turns the keyboard's autocorrect and suggestions on or off. It stays off by default so call signs
  and node commands aren't "corrected". The setting is remembered.

## 1.6
- Saved Winlink gateways: WINLINK 7 now opens a list of gateways. Add as many as you like (call sign, optional
  "via" digipeaters and a # note such as the frequency) and tap one to use it. The gateway you had set is
  kept as the first one.

## 1.5
- Radio handoff: connecting to a Bluetooth radio now asks PocketRepeater and PocketHF to let go of it first,
  so there's no more force stopping. If the other app is in the middle of something, you're asked
  before it's cut off. All the apps need this update for it to work between them.
- Swiping PocketPacket away from recent apps now disconnects the Bluetooth radio. RADIO 0 (Keep BT when
  closed) turns that off.
- Stopping the monitor while it's still connecting to a Bluetooth TNC now stops right away.
- Scanning frees the radio from the other apps first, because a connected radio doesn't show up in a scan.
- If the radio can't be reached, there's a shortcut to Android's app settings, for when an app that
  isn't one of these has it.

## 1.4.1
- Bluetooth TNC: picking one now connects to it right away, instead of waiting for the next start.
- BLE TNCs picked from the scan are connected over BLE only, and found again by name when their
  Bluetooth address changes (a Baofeng UV-5R Mini with the APRS KISS app does this).
- If a BLE TNC won't connect, the message says which step failed, and it tries twice.

## 1.4
- Stations heard (packet): who's on the channel, with node aliases (from NODES broadcasts), BBS,
  RMS and digi labels, heard direct or via a digi, how long ago and how many frames. In the
  terminal, the HEARD quick key (in place of HELP) or /j prints it; /j 6h or /j all picks another
  time window. MONITOR 4 has the full list with a time window setting (15 min, 1 h, 6 h, 24 h, all):
  tap a station to connect (through the same digi if needed) or save it. Kept for 24 hours.
- AIOC (All-In-One Cable) PTT: PocketPacket keys an AIOC on its serial port (DTR on, RTS off).
  RADIO 1 shows AIOC DTR when one is plugged in. Its sound card already worked.
- The terminal's channel monitor now starts ON. MON or /m still turns it off.
- Help and README: setting up a BTECH UV-PRO as a Bluetooth TNC (KISS on, Digital Mode and
  location sharing off, close the BTECH app), and the AIOC.

## 1.3
- The MODE control on the home screen is now a slide switch: PACKET on the left, APRS on the right.
  Tap it to flip.
- Switching modes pops up a reminder to retune the radio (144.390 for APRS, your node's frequency
  for packet), with a button to switch back if it was a mistake.
- Terminal: a CLEAR button on the line under the status clears the screen. Session logs still keep
  everything.

## 1.2.2
- Help and README: how to use a BTECH APRS cable (radio VOX, no DigiRig) instead of a DigiRig,
  from a user who has it working: VOX level 2, squelch around 4, longer TX delay.

## 1.2.1
- Test release for the in-app updater. No other changes.

## 1.2
- Updates download and install inside the app. The Update page (CONFIG 8) now has
  "Download & install", shows progress, checks the file is a newer PocketPacket, and opens
  Android's installer, so it no longer depends on the browser's download page. The first
  time, Android asks you to allow PocketPacket to install apps. If a download fails, you can
  still download it in the browser.

## 1.1.2
- New app icon design.

## 1.1.1
- New app icon: the HRL badge now says PP.

## 1.1
- Update check: PocketPacket asks GitHub once a day (when the app opens) whether a newer release
  is out, and shows an UPDATE banner on the home screen if so. CONFIG 8 checks now and opens the
  update page (download the APK, release notes, or "Not now"); CONFIG 9 turns the daily check off.
  It only reads the public release list and sends nothing about you or the phone.

## 1.0.2
- Every screen's header shows a PACKET MODE or APRS MODE badge, so you always know which
  mode you're in.

## 1.0.1
- Monitor: NET/ROM routing broadcasts (NODES) from BPQ, JNOS and other nodes are decoded into a
  readable route list instead of garbled characters. Node-to-node NET/ROM traffic shows who's
  talking and the text inside.
- Monitor: other binary frames (compressed Winlink transfers, IP) show a one-line summary
  instead of junk characters.

## 1.0 — first public release
- First-run setup guide (also CONFIG 7).
- Home screen order: MONITOR, TERMINAL, WINLINK, CONFIG, RADIO, HELP (APRS on top in APRS mode).
- MIT licence, third-party notices, signed release builds.

## 0.9 — Winlink
- Winlink email over packet (to an RMS gateway) or over the internet (telnet to the CMS).
- Inbox, outbox, sent and archive; reply, reply all, forward, edit; attachments to Downloads.
- Secure login; live session screen with protocol trace and Stop.
- B2F and LZHUF ported from wl2k-go (Pat).

## 0.8 — APRS
- APRS mode: stations heard, messages with acks and retries, GPS or fixed-position beacons,
  SmartBeaconing, symbol picker.
- Decodes uncompressed, compressed and Mic-E positions, objects, items, status, messages and
  third-party packets.
- Shares positions with APRS2TAK (same broadcast format as APRSdroid).

## 0.7 — Bluetooth TNC
- Bluetooth KISS TNCs: Classic SPP, BLE KISS, Nordic UART and auto-detected BLE serial services.

## 0.6
- The prompt and status follow you through a chain of nodes.
- Typing box grows to 4 lines, no autocorrect; command history.
- Quick keys change with the situation.
- Says who ended a session.
- Saved routes through node networks (`/r NAME`), waiting for each "Connected to".
- BBS message editor.
- Session logs: read, share or save to Downloads.

## 0.5
- Band-pass filter in front of the decoder (fixes handhelds that add low-frequency rumble).
- Help and system check: squelch 0, VOX off.

## 0.4
- RADIO section: PTT, TX delay, TX tail, TX audio level, RX audio source, send test packet,
  30-second audio recorder.
- PTT released on the transmission's real length.
- The station's own transmissions heard back through the cable are ignored.
- AUDIO meter states: TX, SILENT, GOOD, TOO LOUD.

## 0.3
- Terminal: AX.25 connected mode with its own PTT and carrier sense; saved stations; quick keys.

## 0.2
- Packet monitor and log; HRL look, themes and boot screen.
