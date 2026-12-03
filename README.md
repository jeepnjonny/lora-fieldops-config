# LoRa FieldOps Config (Android)

Android app for configuring [LoRa FieldOps APRS trackers](https://github.com/KJ7NYE/LoRa_FieldOps_APRS_Tracker)
over USB-OTG serial or Bluetooth LE.

## Coverage logger

An optional logger that records what the connected tracker transmits and hears, and
uploads it to the [APRS Coverage](https://github.com/jeepnjonny/aprs-coverage) website
(see its README, "Device log uploads"). The site uses these logs to compare two trackers
exactly instead of estimating. It is off by default and changes nothing about
configuring a tracker. While it is off, the app sends nothing anywhere.

**Setup**

1. On the website, open the Account tab, then Upload keys, and create a key (it starts with `acv_`).
   Register the tracker as one of your devices.
2. In the app: connect screen → *Logger & APRSdroid settings* (or the *Link* tab while
   connected over Bluetooth). Turn it on and enter the key. Leave the device callsign
   blank to use the connected tracker's own: its callsign, or `CALLSIGN:TACTICAL` when a
   tactical callsign is set (the tracker then beacons as an object). Type one to override it.
3. Connect to the tracker over Bluetooth. Logging starts automatically.

**How it works**

- It listens on the tracker's Bluetooth KISS service alongside the setup link, so it
  works only over Bluetooth, and only with trackers set up for Bluetooth configuration
  ("Require PIN" on).
- **The tracker allows one Bluetooth phone at a time.** APRSdroid can't connect to the
  tracker directly while the logger is. Use *Share with APRSdroid* (below) instead.
- Each packet is stamped with the phone's clock. Your own packets are uploaded as `tx`.
  Everything heard is uploaded as `rx`, including your own packets repeated by a digipeater.
  When the firmware reports RSSI/SNR, those values are attached to the `rx` entries.
- Entries are queued on the phone, so they survive the app being closed. They are uploaded
  every minute while connected, and in the background with retries once the phone is online.
- While logging, a notification ("Logging K7ABC-9: N sent, M heard, Q queued") keeps it
  running with the screen off. If the link drops, the app keeps reconnecting to the same tracker.
- Optional: "Record setting changes as device notes" adds a note such as
  `beacon rate 120 → 60 s` when you save settings. Passwords, PINs, passcodes,
  unlock tokens, the fixed position, Wi-Fi networks, the APRS-IS server and filter
  and the Bluetooth name are never included.
- The upload key is stored encrypted on the phone. If the website rejects the key
  or the device, uploads stop and the logger screen shows why. They start again
  after you change a setting.

## Share with APRSdroid

Lets [APRSdroid](https://aprsdroid.org/) use the tracker through this app's Bluetooth
connection, so you can send and receive APRS messages while the coverage logger runs.
Off by default.

**Setup**

1. In the app: connect screen → *Logger & APRSdroid settings* (or the *Link* tab while
   connected over Bluetooth). Turn on *Let APRSdroid use this tracker*. The port defaults
   to 8001.
2. In APRSdroid's preferences: connection protocol *TNC (KISS)*, connection type *TCP/IP*,
   server `127.0.0.1` and the port from step 1.
3. Use the tracker's callsign as APRSdroid's callsign, so replies and acks reach you, and
   turn off APRSdroid's own position reports (the tracker already beacons).
4. Connect to the tracker over Bluetooth in this app, then start APRSdroid.

**How it works**

- The app listens on 127.0.0.1 (this phone only) while the switch is on and a tracker is
  connected over Bluetooth. Every packet the tracker hears or sends goes to APRSdroid;
  every packet APRSdroid sends goes to the tracker, which transmits it. Messages
  APRSdroid addresses to the tracker itself (queries, remote config) are answered by
  the tracker instead of being transmitted.
- It uses the same Bluetooth KISS link as the coverage logger, so it works only over
  Bluetooth, and only with trackers set up for Bluetooth configuration ("Require PIN" on).
- Only KISS data frames pass through. The tracker's RSSI/SNR reports and APRSdroid's
  KISS parameter frames are dropped.
- The app keeps running with the screen off (the *Tracker link* notification) and
  reconnects to the tracker if the link drops. APRSdroid stays connected meanwhile.
- Any app on the phone can connect to the port while it's on, and send through the tracker.

## Credits

APRS symbol icons are from [hessu/aprs-symbols](https://github.com/hessu/aprs-symbols)
by Heikki Hannikainen, OH7LZB, the set used by aprs.fi. Licensing varies by symbol:
Hessu's original drawings are CC BY-SA 2.0, many are vectorized from the classic
WA8LMF / G4IDE / KH4G set, and a few are company logos owned by their companies. See
that repository's [COPYRIGHT.md](https://github.com/hessu/aprs-symbols/blob/master/COPYRIGHT.md)
for each symbol.
