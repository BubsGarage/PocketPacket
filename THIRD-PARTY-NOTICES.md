# Third-party notices

PocketPacket includes work from these projects. Their licenses are kept in `docs/`.

## wl2k-go (Pat's Winlink library)
- Used for: the Winlink B2F protocol, secure login and message format, ported to Java in
  `core/B2fSession.java`, `core/WlMessage.java` and `core/Lzhuf.java`; and the LZHUF reference
  files in `tools/testdata/lzhuf/`.
- Copyright (c) 2014-2017 Martin Hebnes Pedersen (LA5NTA). MIT License.
- https://github.com/la5nta/wl2k-go. License: `docs/wl2k-go-LICENSE.txt`.

## Pat
- Used for: the Winlink gateway list. `app/src/main/assets/gateways.txt` is a cut-down copy of
  `internal/cmsapi/gateway_status.json.gz` from Pat's repository, and "Update the list" downloads that
  file. The gateway data comes from the Winlink system. No Pat code is used.
- Copyright (c) 2020 Martin Hebnes Pedersen (LA5NTA). MIT License.
- https://github.com/la5nta/pat. License: `docs/pat-LICENSE.txt`.

## Nationwide Amateur Radio Packet Directory
- Used for: the packet node list. `app/src/main/assets/nodes.txt` is a cut-down copy (call signs, aliases,
  frequencies, grid squares and dates only) made by `tools/MakeNodes.java`, and "Update the list" downloads the
  newest copy from this repository.
- Conceived, created and compiled by Prof. Chris Lance, WW2BSA. Format copyright 2018-2026 Chris Lance.
- **The list is not covered by PocketPacket's MIT licence**: ask WW2BSA before using it
  in anything else.
- http://www.ww2bsa.org

## lzhuf.c
- Used for: LZHUF compression (via wl2k-go's port, from JNOS 2).
- LZSS by Haruhiko Okumura, adaptive Huffman coding by Haruyasu Yoshizaki, edited by Kenji
  Rikitake. Licence: "Use, distribute, and modify this program freely".
- History and terms: `docs/lzhuf-COPYRIGHT.txt`.

## DejaVu Sans Mono
- Used for: the app's font (`app/src/main/res/font/`).
- Bitstream Vera / DejaVu license. License: `docs/DejaVu-fonts-LICENSE.txt`.

## Winlink
PocketPacket talks to the Winlink system using its published B2F protocol. It is not
affiliated with or endorsed by the Winlink Development Team or the Amateur Radio Safety
Foundation. Winlink is a trademark of ARSFI.
