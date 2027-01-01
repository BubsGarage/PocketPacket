package com.bubsgarage.pocketpacket;

/**
 * In-app help pages. Same markup as APRS2TAK, rendered by MainActivity:
 *   "# TITLE"         section heading
 *   "- text"          bullet
 *   "1. text"         numbered step
 *   "> text"          tip (highlight colour)
 *   "! text"          warning (alert colour)
 *   "@action|Label"   tappable button row (actions handled in MainActivity)
 *   ""                blank line
 *   anything else     paragraph
 */
final class HelpText {

    static final String[] IDS = {"quick", "terminal", "radio", "battery", "trouble", "check", "bluetooth", "aprs", "winlink", "about"};
    static final String[] MENU = {"Quick start", "Terminal & connecting", "Radio & DigiRig setup",
            "Battery & background", "Troubleshooting", "System check", "Bluetooth TNC radios", "APRS mode & APRS2TAK", "Winlink email", "About"};

    static String title(String id) {
        switch (id) {
            case "quick": return "QUICK START";
            case "terminal": return "TERMINAL";
            case "bluetooth": return "BLUETOOTH TNC";
            case "aprs": return "APRS MODE";
            case "winlink": return "WINLINK";
            case "radio": return "RADIO SETUP";
            case "battery": return "BATTERY";
            case "trouble": return "TROUBLESHOOT";
            case "about": return "ABOUT";
            default: return "HELP";
        }
    }

    static String desc(String id) {
        switch (id) {
            case "quick": return "From plugged in to connected";
            case "terminal": return "Connect to a node, BBS or station";
            case "bluetooth": return "A radio or TNC instead of the DigiRig";
            case "aprs": return "Stations, messages, beacons, ATAK";
            case "winlink": return "Radio email through a gateway";
            case "radio": return "Handheld, DigiRig and audio level";
            case "battery": return "Keep monitoring with the screen off";
            case "trouble": return "Fixes, by symptom";
            case "about": return "Hamer Radio Labs";
            default: return "";
        }
    }

    static String[] page(String id) {
        switch (id) {
            case "quick": return QUICK;
            case "terminal": return TERMINAL;
            case "bluetooth": return BLUETOOTH;
            case "aprs": return APRS;
            case "winlink": return WINLINK;
            case "radio": return RADIO;
            case "battery": return BATTERY;
            case "trouble": return TROUBLE;
            case "about": return ABOUT;
            default: return new String[]{"Page not found."};
        }
    }

    private static final String[] QUICK = {
            "PocketPacket is a packet radio station on your phone. It listens to 1200-baud packet "
                    + "through a DigiRig and a handheld, shows everything it hears, and connects to "
                    + "nodes, BBSes and other stations by itself. No TNC, no computer.",
            "",
            "# WHAT YOU NEED",
            "- A handheld on your packet frequency, for example 145.050",
            "- A DigiRig with its audio and PTT cable for your radio",
            "- A USB-C cable or adapter from the DigiRig to the phone",
            "",
            "# FIRST TIME",
            "1. Close APRSdroid or any other app using the DigiRig. Only one app can use it at a time.",
            "2. Set My callsign (CONFIG 1). The terminal uses it with -7 unless you pick another (CONFIG 6).",
            "3. Plug in the DigiRig and tune the radio to the packet frequency. On the radio: squelch 0, VOX off.",
            "4. Tap MONITOR 1. Allow audio when asked. That's how Android names audio from the DigiRig.",
            "5. Set the radio volume so AUDIO peaks around 30-70% while packets are on the air.",
            "",
            "# THE MAIN SCREEN",
            "- OPEN TERMINAL is the quickest way in. In APRS mode that button opens your messages instead.",
            "- Tap a section's title, like [C] CONFIG, to open it or fold it up. PocketPacket remembers which ones you keep open.",
            "- CONFIG 1 means item 1 in the CONFIG section.",
            "",
            "# MOVING TO A NEW PHONE",
            "1. Old phone: CONFIG, Move to a new phone, Save to a file. Turn on Winlink mail if you want your messages in it too.",
            "2. Get the file onto the new phone: USB cable, Quick Share, a memory card.",
            "3. New phone: the same page, Open a backup file. You see what's in it, and choose to add what's missing or to replace "
                    + "what's there. Stop the monitor first.",
            "4. Enter your Winlink password again (WINLINK 8), and pick your Bluetooth radio again (RADIO 9).",
            "! The file isn't locked. Don't post it in public. If a saved route types a password, that's in it too; the page warns you.",
            "",
            "# CONNECT",
            "1. Tap OPEN TERMINAL on the main screen. It starts the monitor too, if it's off.",
            "2. Type  c  and your local node's call or alias (for example  c MYNODE) and tap Enter. Allow USB access the first time (that's PTT).",
            "3. When it says *** Connected, type node commands like ? or BBS.",
            "4. Type B to log off, or /d to disconnect.",
            "",
            "> If the node can't hear you, see Help 3 for TX audio level and TX delay.",
            "",
            "@term|Open the terminal",
            "@monitor|Start or stop the monitor",
    };

    private static final String[] TERMINAL = {
            "The terminal works like the Packet Terminal in Go Bag Command, but the phone does "
                    + "everything itself: the modem, PTT and the AX.25 connection.",
            "",
            "# COMMANDS",
            "- c CALL : connect, for example  c MYNODE",
            "- c CALL via DIGI,DIGI : connect through digipeaters or nodes",
            "- /d : disconnect",
            "- /s : saved stations (tap one to connect)",
            "- /m : channel monitor on/off. It starts ON: everything heard on the channel shows here, dimmed",
            "- /j : stations heard (who's on the channel). /j 6h or /j all for another time window",
            "- /call N0CALL-7 : the call sign the terminal uses",
            "- /clear : clear the screen",
            "- /ac : keyboard autocorrect on/off (also CONFIG 0, and ABC while connected). Off by default, so call signs and commands aren't changed; turn it on for chatting",
            "Any other /command (like /ex) goes to the station you're connected to. // sends a line starting with /.",
            "",
            "- /r NAME : run a saved route,  /stop : stop it",
            "- /msg : write a BBS message,  /logs : saved sessions",
            "",
            "# QUICK KEYS",
            "- Not connected: CONN, ROUTES, STATIONS, ▲ (earlier lines), MON, HEARD",
            "- Connected: BYE (sends B), ?, /EX, ▲ ▼ (earlier lines), MSG, ABC (autocorrect on/off), DISC",
            "- While a route or message runs: STOP",
            "",
            "# FINDING A NODE",
            "- /s (or STATIONS), then Find nodes near me: packet nodes, BBSes and mailboxes, nearest first, from the "
                    + "phone's GPS or a grid square you type, with frequency, distance and direction.",
            "- Filter by frequency works like the gateway finder's: tap one in use within 100 miles, or type your own.",
            "- Tap a node to connect or to save it to your stations. PocketPacket shows the frequency and waits "
                    + "until you say the radio is set.",
            "- It works with no internet. The list's date is at the top; Update the list gets the newest one when you're online.",
            "- Each entry shows the month it was last updated. Old ones may be off the air, and positions aren't exact.",
            "- The list is the Nationwide Amateur Radio Packet Directory by Chris Lance WW2BSA. Corrections and new "
                    + "stations go to him: www.ww2bsa.org.",
            "",
            "# STATIONS HEARD",
            "- HEARD (or /j) lists the stations heard on the channel: call, what it is (node, BBS, RMS, digi), "
                    + "heard direct or via a digi, how long ago, and how many frames.",
            "- MONITOR 4 shows the same list. Tap a station to connect to it (through the same digi if it "
                    + "wasn't heard direct) or save it. ◄ ► sets the time window: 15 min, 1 h, 6 h, 24 h or all.",
            "- The list is kept for 24 hours, even when the app is closed. Your own calls are left out.",
            "",
            "# SAVED ROUTES",
            "A route types a whole path for you. Saved as:  NAME: FIRST STATION > hop > hop",
            "Example:  FAR BBS: MYNODE > c 1 nodeb s > c farbbs s > bbs",
            "- It connects to the first station, then types each hop and waits for 'Connected to' or 'LINK MADE' before the next.",
            "- It stops if a node says Failure, Busy or similar, or after 3 minutes without an answer.",
            "> Add 's' to node connects (c nodec s). Then a failed hop drops you back at the last node instead of disconnecting you.",
            "",
            "# BBS MESSAGES (TRIAL)",
            "1. Get to the BBS prompt (for example with a route).",
            "2. Tap MSG. Fill in To, Subject and the message.",
            "3. SEND types S CALL, the subject, your lines and /EX, answering the BBS's prompts.",
            "- Send command S suits KPC and many BBSes; BPQ uses SP for a personal message.",
            "",
            "# SESSION LOGS",
            "- Every session is saved, like the desktop terminal's sessions folder. TERMINAL 4 lists them; open one to read, share or save it to Downloads.",
            "",
            "# THE SCREEN",
            "- ● CONNECTED, ◌ CONNECTING or ○ not connected at the top. Deep in a chain it also shows where you are (at FARBBS), and the prompt follows: FARBBS>",
            "- The typing box grows to 4 lines for long messages. There's no autocorrect, so call signs and commands go out exactly as typed.",
            "- When a session ends it says who ended it: the node, or you.",
            "- Your typed lines in the station colour, *** messages bright, problems in red",
            "- TX lights up while the phone is transmitting",
            "- When a station asks for a password, what you type is hidden",
            "",
            "# IF IT WON'T CONNECT",
            "- No answer: the station didn't hear you, or you didn't hear it. Check TX audio level and TX delay (Help 3).",
            "- Busy: the station answered but won't take a connection right now.",
            "- Don't use the same call and SSID as your node, BBS or another program on the air.",
            "",
            "@term|Open the terminal",
    };

    private static final String[] BLUETOOTH = {
            "Instead of the DigiRig, PocketPacket can use a TNC over Bluetooth: a radio with a built-in TNC, "
                    + "or a stand-alone TNC box. The TNC does the modem, PTT and channel access; the phone "
                    + "talks to it in KISS, the standard TNC language.",
            "",
            "# WHAT WORKS",
            "- Classic Bluetooth serial (SPP): Kenwood TH-D74 / TH-D75 in KISS mode, Mobilinkd TNC2 / TNC3, "
                    + "and most stand-alone Bluetooth TNCs.",
            "- BLE with the KISS service: Mobilinkd TNC4 and TNCs that follow it.",
            "- BLE serial (Nordic UART): many ESP32 and home-built TNCs.",
            "- Other BLE TNCs: PocketPacket looks for a send and a receive channel and tries them.",
            "",
            "# SET IT UP",
            "1. Put the radio or TNC in KISS mode (see its manual).",
            "2. Classic Bluetooth: pair it in Android's Bluetooth settings first. BLE: no pairing needed.",
            "3. RADIO 8: switch Radio link to Bluetooth TNC.",
            "4. RADIO 9: pick your TNC from Paired, or Scan for BLE.",
            "- PocketRepeater and PocketHF hand the radio over by themselves. Swiping PocketPacket away disconnects it, unless RADIO 0 (Keep BT when closed) is on.",
            "5. MONITOR 1 starts the link. STATUS shows the TNC and how it's connected.",
            "6. Open the terminal and connect as usual.",
            "",
            "- TX delay and TX tail (RADIO 2 and 3) are sent to the TNC when the link starts.",
            "- The DigiRig settings (PTT, TX audio level, RX audio source, recording) don't apply.",
            "",
            "# IF IT WON'T CONNECT",
            "- Is the TNC on, in KISS mode, and not connected to another app (APRSdroid)?",
            "- Classic: unpair and pair again. Some radios want the pairing PIN 0000 or 1234.",
            "- BLE: scan again with the TNC close by.",
            "- Connects but nothing decodes: check the TNC's own audio settings, and that the radio is on the packet frequency.",
            "",
            "# BTECH UV-PRO / UV-50PRO (AND VGC VR-N76)",
            "1. On the radio: General Settings → KISS TNC → on. Leave Digital Mode OFF.",
            "2. Fully close the BTECH UV Programmer app (Android Settings → Apps → Force stop). The radio talks to one app at a time.",
            "3. Turn off the radio's own location sharing / APRS beacons.",
            "4. Put the packet frequency on the main channel (A), and keep dual watch off the APRS frequency.",
            "5. RADIO 8: Bluetooth TNC. RADIO 9: pick the radio (it's BLE, no pairing needed).",
            "! If the radio jumps to the APRS frequency when you transmit, its Digital Mode or location sharing is on.",
            "- To use the BTECH app again, turn KISS TNC off and reopen the app.",
            "",
            "> Got it working with your radio? Tell us which one at github.com/BubsGarage, so it can go on the list.",
    };

    private static final String[] WINLINK = {
            "Winlink is email over radio. PocketPacket connects to a Winlink RMS gateway on the "
                    + "packet frequency (or to the Winlink server over the internet), sends your "
                    + "outbox and brings in new mail. Your address is your call sign @winlink.org.",
            "",
            "# SETTING UP",
            "1. You need a Winlink account. If you've never used Winlink, the first connection "
                    + "makes one, and the password arrives as your first message. Or create it "
                    + "with Winlink Express or Pat.",
            "2. WINLINK 8: your Winlink call sign (normally without an SSID) and password.",
            "3. WINLINK 7: your gateways. Find gateways near me lists the closest ones. Or add one with its call sign, for example N0CALL-10, plus \"via\" and a "
                    + "digipeater if you can't reach it direct, and # a note like its frequency. Save as many as you like "
                    + "and tap one to use it.",
            "4. Packet mode, radio on the gateway's frequency, monitor running (MONITOR 1).",
            "",
            "# FINDING A GATEWAY",
            "- WINLINK 7, Find gateways near me: nearest first, from the phone's GPS or a grid square you "
                    + "type. Each one shows its frequency, distance, direction and when it was last reported.",
            "- Filter by frequency shows only one frequency: tap one that's in use within 100 miles, or type "
                    + "your own. It stays set until you tap Show all frequencies.",
            "- Only gateways PocketPacket can call are listed: 1200 baud packet, on VHF or UHF, open to "
                    + "everyone. VARA, ARDOP, Pactor and 9600 baud gateways are left out.",
            "- Tap one to save it to your gateways or to connect. PocketPacket shows the frequency and "
                    + "waits until you say the radio is set.",
            "- It works with no internet. The list's date is at the top; Update the list gets the newest "
                    + "published one when you're online. New ones come out every few months.",
            "- Distances are to the middle of the gateway's grid square, so they can be off by about 3 miles.",
            "",
            "# SENDING AND RECEIVING",
            "- WINLINK 4 writes a message. To can be call signs (N0CALL) or email addresses, "
                    + "separated by commas. It waits in the outbox.",
            "- WINLINK 5 calls the gateway and exchanges mail both ways, then hangs up. "
                    + "Watch it on the session screen. Stop ends it at once.",
            "- WINLINK 6 does the same over Wi-Fi or mobile data, no radio needed. Handy to "
                    + "test your account, or to get mail when the radio's packed away.",
            "- New mail pops up as a notification. Attachments can be saved to Downloads.",
            "- To send a photo, tap ATTACH PHOTO while writing. PocketPacket shrinks it first: "
                    + "Small (640 px) is usually 30 to 60 KB. Photo size switches to Medium or Large. "
                    + "ATTACH FILE sends any other file as it is. Tap a file's [ X ] to take it off.",
            "- The message window shows the total size and roughly how long it takes by radio. "
                    + "Winlink may refuse messages over 120 KB.",
            "> 1200 baud moves about 100 bytes a second, less through digipeaters. Keep "
                    + "messages short; a photo can take several minutes. By internet it's seconds.",
            "",
            "# EMAIL BY APRS",
            "WINLINK 0 sends a short message through Winlink's APRS gateway, WLNK-1. Use it when you can reach an APRS "
                    + "igate but no packet gateway.",
            "1. Switch to APRS mode, radio on the APRS frequency, monitor running. Your Winlink account has to match your APRS call.",
            "2. Send a position beacon first. Winlink only answers stations it has heard one from.",
            "3. Write a new message, or pick one from the Outbox. One address, text only, 10 lines at most. If it won't fit, "
                    + "PocketPacket says why and leaves it in the Outbox.",
            "4. You see every packet before it goes. Nothing is sent until you tap Send it.",
            "5. It moves to Sent only when Winlink confirms it. Stop ends it at any time, and it stays in the Outbox.",
            "- Check my mail lists up to 5 waiting messages. Tap one to read it. It stays in your Winlink mailbox.",
            "- If it says it wasn't confirmed, the email may still have gone. Look for it in your Winlink account before sending it again.",
            "! It's public. Anyone can read it on the radio and on APRS websites.",
            "! It needs an igate that hears you, and igates that pass replies back to RF. Without the replies you can't log in.",
            "",
            "# YOUR PASSWORD",
            "By APRS, Winlink asks for three characters of your password, a different three each time. PocketPacket sends those "
                    + "mixed with three made-up ones, never the whole password. Someone who listens to many logins could work out "
                    + "parts of it, so don't use it anywhere else.",
            "In a normal session, Winlink uses secure login: the gateway sends a challenge and PocketPacket answers "
                    + "with a code worked out from your password. The password itself never goes "
                    + "on the air. It's kept in PocketPacket's private storage on this phone.",
            "",
            "# WHEN IT DOESN'T WORK",
            "- Login failed: check the password (it's case-sensitive) at winlink.org.",
            "- \"isn't a gateway\": that call sign is a node or BBS, not an RMS. Check the call.",
            "- No answer: same checks as the terminal. Can you connect to the gateway from the "
                    + "terminal (c N0CALL-10)? You should see a [WL2K-...] line.",
            "- The session screen shows every protocol line, and Session log keeps the last one.",
            "",
            "# THE RULES",
            "Winlink is amateur radio: no business or commercial messages, no encryption, and "
                    + "everything you send can be read by monitoring stations. The Winlink system "
                    + "enforces third-party rules for countries the US has no agreement with.",
            "",
            "PocketPacket's Winlink code is ported from Pat's wl2k-go (Martin Hebnes Pedersen "
                    + "LA5NTA, MIT licence), with LZHUF compression from lzhuf.c (Okumura, "
                    + "Yoshizaki, Rikitake). PocketPacket isn't affiliated with the Winlink "
                    + "Development Team.",
            "",
            "@help:radio|Radio & DigiRig setup",
    };

    private static final String[] APRS = {
            "APRS mode turns PocketPacket into an APRS station: it shows who's on the air and where, "
                    + "sends and receives APRS messages, and beacons your position from the phone's GPS. "
                    + "Same DigiRig (or Bluetooth TNC), same radio.",
            "",
            "# GETTING ON THE AIR",
            "1. Tune the radio to your region's APRS frequency: 144.390 MHz in North America, 144.800 in Europe. "
                    + "PocketPacket works out the right one and shows it as FREQ in STATUS. Squelch 0, VOX off, "
                    + "same as for packet.",
            "2. Tap MODE on the main screen to switch to APRS. Allow location when asked.",
            "3. Check APRS 7 (your APRS call). It starts as your terminal call, for example N0CALL-7. "
                    + "-7 is the usual SSID for a handheld, -9 for a car.",
            "4. Start the monitor (MONITOR 1). Stations show up in APRS 1 as they're heard.",
            "- In the packet log and the terminal monitor, each APRS packet gets a plain-English "
                    + "line under it (» ...): position, distance and direction from you, speed, "
                    + "status, weather, or the message text.",
            "5. Tap Beacon now (APRS 3) to send your position. Look yourself up on aprs.fi to see if "
                    + "a digipeater or iGate heard you.",
            "",
            "# THE FREQUENCY WHERE YOU ARE",
            "- PocketPacket goes by the country of the mobile network your phone is on, or your position when "
                    + "there's no network. If you travel somewhere with a different APRS frequency, it tells you.",
            "- To pick one yourself, open APRS 1 and tap APRS frequency.",
            "- It doesn't retune the radio. Do that by hand.",
            "@aprsfreq|APRS frequency",
            "",
            "# BEACONS",
            "- SMART (the default) beacons every 30 minutes when you're still, more often the faster "
                    + "you go (every 90 s at highway speed), and right after a turn.",
            "- Or pick a fixed rate (1 to 30 minutes), or OFF to only beacon when you tap Beacon now.",
            "- Position (APRS 5): blank uses the GPS. For a home station type a fixed spot, like "
                    + "34.0522, -118.2437. A fixed spot never moves and doesn't need the GPS.",
            "- Path (APRS 8): WIDE1-1,WIDE2-1 is right for most places. Use WIDE2-1 in a car in a "
                    + "busy area, or leave it blank if you only want to reach one nearby digi or iGate.",
            "> Keep beacons sensible: every packet ties up the channel for everyone in range.",
            "",
            "# MESSAGES",
            "- APRS 2 lists your conversations. Tap a station's page, then Message, or New message.",
            "- Messages are up to 67 characters. PocketPacket sends each one up to 5 times (30 s, 1, 2, "
                    + "4 min apart) until the other station acks it. ✓ means it was delivered.",
            "- Messages to you are acked automatically and pop up as a notification.",
            "> To text a phone or email from APRS, gateways like SMSGTE and EMAIL-2 work if an iGate "
                    + "hears you. Look up their rules first.",
            "",
            "# WEATHER BY MESSAGE",
            "APRS 2, Weather request asks an automatic station on the internet for the weather. No internet on the "
                    + "phone needed, but an igate has to hear you.",
            "- WXBOT: US forecasts, for your position, a grid square, a town or a ZIP code.",
            "- WXYO: worldwide forecasts for the next 36 hours, for your position or a grid square.",
            "- WXNOW: readings from the weather stations nearest you. It goes by your last position beacon, so beacon first.",
            "- The page shows the exact message. Nothing goes out until you tap Send it.",
            "- The request and the answers are together in that service's messages.",
            "! In some areas igates don't pass replies back to RF. Then you won't get a forecast even if your request arrived.",
            "> These are run by volunteers, some on small home computers. Ask when you need it, not over and over.",
            "",
            "# APRS2TAK AND ATAK",
            "PocketPacket shares every position it hears the same way APRSdroid does. In APRS2TAK 1.3 "
                    + "or later, set Source to PocketPacket (or Both). APRS stations then show up in "
                    + "ATAK with no APRSdroid needed.",
            "- APRS 0 turns this sharing on or off.",
            "- Your own beacons are shared too. APRS2TAK hides them (ATAK already shows you) but uses "
                    + "them for its test marker.",
            "",
            "# PACKET AND APRS",
            "The terminal still works in APRS mode, but APRS and your node are on "
                    + "different frequencies, so you'll want packet mode for the terminal. Switching modes doesn't "
                    + "retune the radio. Do that by hand.",
            "",
            "@help:radio|Radio & DigiRig setup",
            "@check|System check",
    };

    private static final String[] RADIO = {
            "# RECEIVE",
            "- Tune to your node's frequency (most are between 145.010 and 145.090).",
            "- Squelch at 0 (fully open). PocketPacket finds packets in the hiss itself. Any radio squelch opens too late and chops off the start of the other station's reply.",
            "- The AUDIO bar in STATUS should peak around 30-70% (GOOD) while a packet plays.",
            "! TOO LOUD means the sound is clipping. Turn the volume down.",
            "",
            "# TRANSMIT",
            "- PTT (RADIO 1): DigiRig RTS keys the radio through the DigiRig cable. Use radio VOX only if your cable has no PTT line, like a BTECH APRS cable (see BTECH CABLE below).",
            "! Turn the radio's VOX OFF when PTT is DigiRig RTS. VOX holds the radio on the air after each packet and covers up the other station's answer.",
            "- The first time it transmits, Android asks to allow USB access to the DigiRig. Allow it.",
            "- TX audio level (RADIO 4): how loud the tones go into the radio. Too low and the node can't decode you; too high and it distorts. Start at 50%.",
            "- The phone's media volume also sets the level into the DigiRig. Keep it the same each time.",
            "- TX delay (RADIO 2): time for the radio to key up before data starts. 300 ms suits most handhelds. If the first packet is never heard, raise it.",
            "- TX tail (RADIO 3): how long the radio stays keyed after the data. Keep it short; raise it only if the end of your packets gets cut off.",
            "",
            "# SETTING TX AUDIO LEVEL",
            "1. Tap RADIO 6 (Send test packet) a few times, near your node.",
            "2. Look at the node's Direwolf log. Each packet it hears shows 'audio level = N'.",
            "3. Aim for about 50 (Direwolf's own advice). Lower or raise RADIO 4 and test again.",
            "! If the node's log shows nothing at all, the node isn't decoding you: check that the radio keys up, then raise RADIO 4.",
            "",
            "# DIGIRIG",
            "- PocketPacket finds the DigiRig on its own and takes its audio with Android's voice processing turned off.",
            "- If STATUS says Phone mic, unplug the DigiRig, plug it back in, then stop and start the monitor.",
            "- Only one app gets the audio input at a time. If AUDIO says SILENT, close the other app (recorder, APRSdroid).",
            "- RX audio source (RADIO 5): raw, voice or mic. If packets never decode, try the next one.",
            "- RADIO 7 records 30 s of exactly what the decoder hears, to Downloads, so it can be checked on a computer.",
            "",
            "# AIOC (ALL-IN-ONE CABLE)",
            "- The AIOC works like a DigiRig: plug it into the phone and the radio, and PocketPacket uses its sound card.",
            "- PTT (RADIO 1) shows AIOC DTR when the AIOC is plugged in. Allow USB access when Android asks.",
            "- Radio VOX off, squelch 0, same as a DigiRig.",
            "- AIOC firmware 1.2 or newer keys on DTR with RTS off, which is what PocketPacket sends.",
            "",
            "# BTECH CABLE (NO DIGIRIG)",
            "A BTECH APRS cable (or any phone-to-radio audio cable without a PTT wire) works too. The radio keys itself with its own VOX.",
            "1. RADIO 1 (PTT): set it to radio VOX.",
            "2. RADIO 8 (Radio link): leave it on DigiRig. With no DigiRig plugged in, PocketPacket uses the phone's headset jack (or a USB-C headphone adapter).",
            "3. On the radio: VOX on at a low level (2 worked for users), with the shortest VOX delay.",
            "4. Squelch: start low, around 4. With a VOX cable, squelch 0 can hold the radio keyed. Raise it until the radio stops keying on its own.",
            "5. RADIO 2 (TX delay): raise it to about 600 ms so VOX has time to key up before the data starts.",
            "6. RADIO 6 (Send test packet): the radio should key, send, and drop back to receive.",
            "- STATUS says Phone mic (DigiRig not found). That's expected with a cable.",
            "- APRS works well. Node, BBS and Winlink sessions are slower, because VOX holds the radio on the air a moment after each packet.",
            "! If one radio stays keyed no matter what, try another. Some radios' VOX doesn't get along with these cables.",
            "",
            "> The log line format is FROM>TO,DIGI* <TYPE C/R S# R# P/F>. Frames the phone sent are marked TX.",
    };

    private static final String[] BATTERY = {
            "PocketPacket keeps listening with the screen off. It shows a notification while the monitor runs.",
            "",
            "Some phones still stop background apps to save battery. If the log has gaps after the screen has been off a while:",
            "1. Tap the button below and allow PocketPacket to run unrestricted.",
            "2. Check CONFIG 5 says [OK].",
            "",
            "@battery|Battery: allow unrestricted",
            "@notif|Allow notifications",
    };

    private static final String[] TROUBLE = {
            "# NOTHING SHOWS UP",
            "- Is the monitor running? STATUS should say [RUNNING].",
            "- Does the AUDIO bar move when you hear a packet on the radio? If not, check the cable and volume.",
            "- Is another app (APRSdroid) using the DigiRig? Close it and restart the monitor.",
            "",
            "# CONNECTS, THEN NOTHING / SPOTTY",
            "- Radio squelch must be 0 (open). A squelch chops the start of every reply.",
            "- Radio VOX must be off. VOX keeps you transmitting while the node answers.",
            "",
            "# RADIO STAYS KEYED (BTECH / VOX CABLE)",
            "- Raise the radio's squelch a little (around 4). Squelch 0 can hold VOX on.",
            "- Lower the radio's VOX level (2 is a good start) and lower TX audio level (RADIO 4).",
            "- Still stuck on: try a different radio. Some don't work well with VOX cables.",
            "",
            "# THE NODE DOESN'T ANSWER",
            "- Watch the radio: does it key up (TX light) when you connect? If not, check PTT (RADIO 1) and USB access (Help 6).",
            "- It keys up but no answer: send a test packet (RADIO 6) and look at the node's Direwolf log (Help 3).",
            "- The terminal says transmit audio went somewhere other than the DigiRig: replug the DigiRig, restart the monitor.",
            "- Listen on another radio: the tones should sound clean, not distorted.",
            "",
            "# INPUT SAYS PHONE MIC",
            "- Unplug the DigiRig, plug it back in, then stop and start the monitor.",
            "- Try a different USB-C adapter. Some only carry power.",
            "",
            "# TOO LOUD",
            "- Turn the radio volume down until the bar stays under about 70%.",
            "",
            "# STOPS WITH THE SCREEN OFF",
            "- See Help 4 (Battery & background).",
            "",
            "# MICROPHONE PERMISSION",
            "- Android calls the DigiRig's audio a microphone. Allow it in Settings, Apps, PocketPacket, Permissions.",
            "",
            "@check|Run system check",
    };

    private static final String[] ABOUT = {
            "PocketPacket is packet radio in your pocket: a DigiRig, a handheld and your phone. "
                    + "Its own software modem, PTT and AX.25 connection do what a TNC does. "
                    + "No TNC, no internet, no computer.",
            "",
            "# HAMER RADIO LABS",
            "A Hamer Radio Labs project, from Bub's Garage.",
            "",

            "# CREDITS",
            "- Winlink protocol and LZHUF compression ported from wl2k-go, the library behind Pat "
                    + "(Martin Hebnes Pedersen LA5NTA, MIT licence)",
            "- Winlink gateway list published by Pat (Martin Hebnes Pedersen LA5NTA, MIT licence). The "
                    + "data comes from the Winlink system",
            "- Packet node list: Nationwide Amateur Radio Packet Directory, compiled by Prof. Chris Lance WW2BSA "
                    + "(www.ww2bsa.org)",
            "- Weather services: WXBOT by Martin Nile KI6WJP, WXYO by Florin YO8SDE, and WXNOW by the APRSD project. "
                    + "PocketPacket only sends them messages",
            "- Email by APRS uses APRSLink, a service of the Winlink system. PocketPacket only sends it messages",
            "- lzhuf.c by Haruhiko Okumura, Haruyasu Yoshizaki and Kenji Rikitake",
            "- DejaVu Sans Mono font (Bitstream Vera license)",
            "- Look and colour themes from Go Bag Command and APRS2TAK",
            "Not affiliated with the Winlink Development Team.",
            "",
            "# LICENCE",
            "PocketPacket is free software under the MIT licence: use it, change it, share it. "
                    + "The source is on GitHub.",
            "",
            "# COPYRIGHT",
            "(c) 2026 Bub's Garage. HRL and Hamer Radio Labs, including the HRL name, logos and badge, "
                    + "are the property of Bub's Garage.",
            "",
            "@github|github.com/BubsGarage",
    };
}
