# Third-party notices

PocketPacket includes work from these projects. Their licenses are kept in `docs/`.

## wl2k-go (Pat's Winlink library)
- Used for: the Winlink B2F protocol, secure login and message format, ported to Java in
  `core/B2fSession.java`, `core/WlMessage.java` and `core/Lzhuf.java`; and the LZHUF reference
  files in `tools/testdata/lzhuf/`.
- Copyright (c) 2014-2017 Martin Hebnes Pedersen (LA5NTA). MIT License.
- https://github.com/la5nta/wl2k-go. License: `docs/wl2k-go-LICENSE.txt`.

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
