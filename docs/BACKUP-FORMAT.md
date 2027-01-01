# The HRL backup file

One file format for all the Hamer Radio Labs apps. `HrlBackup.java` reads and writes it and has nothing in it that
belongs to one app, so it can be copied to the next app as it is. Each app keeps its own list of what to save
(PocketPacket's is `BackupKeys.java`).

It's an ordinary zip:

```
backup.txt                      the settings
files/winlink/inbox/ABC.b2f     other files, if the app has any (PocketPacket: Winlink mail, only if asked for)
```

`backup.txt` is UTF-8, one thing per line:

```
HRL-BACKUP 1
app PocketPacket
version 2.4.0
made 1790000000000
set string call N0CALL
set bool crt true
set int txDelay 400
set long aprsFreq 144390000
```

- The number on the first line is the format. Raise it only when an older app would read the file wrongly. An app
  refuses a higher number and asks for an update. A later app must still read every lower one.
- `app` is the app it belongs to. Another app refuses it and says which app to open it in.
- `made` is milliseconds since 1970, UTC.
- `set TYPE NAME VALUE`: in a value, a new line is `\n`, a return is `\r` and a backslash is `\\`.
- A reader skips lines and files it doesn't know, so new settings don't need a new format number.

Rules for an app:

- Save from a list of what's allowed, never everything. Passwords, passcodes, Bluetooth pairings and anything that
  only means something on one phone stay out.
- Restore from the same list, and check the type. Show what's in the file first, and ask before replacing anything.
- Take only the files you expect, by exact path.
