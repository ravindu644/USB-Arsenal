<img src="docs/resources/readme/hero.png" alt="USB Arsenal: boot an ISO or share a disk, network over the USB cable, keyboard and mouse on the host" width="100%">

[![Latest release](https://img.shields.io/github/v/release/ravindu644/USB-Arsenal?label=Release&style=for-the-badge)](https://github.com/ravindu644/USB-Arsenal/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg?style=for-the-badge)](./LICENSE)

# USB Arsenal

USB Arsenal turns a rooted Android phone into several USB devices at once, over the one cable:
a drive or CD-ROM holding any image, a network adapter that shares the phone's internet, and a
keyboard and mouse the phone drives. When you stop, the port goes back to Android, so ADB and
file transfer work again.

- **Boot a computer** from an ISO the phone serves as a drive or a CD/DVD, or from
  [Ventoy on a writable drive](docs/recipes.md#boot-many-isos-with-ventoy).
- **Up to eight drives**, each read-only or writable.
- **The phone's internet** over the cable, or a
  [Droidspaces](https://github.com/ravindu644/Droidspaces-OSS) OpenWrt container as the router.
- **A keyboard and mouse**, by hand or from a [Quacky](https://github.com/ravindu644/Quacky)
  script that types a whole install.
- **All at once, on one cable.** Pick what you need and start it in one go, so a PC booted from
  the drive stays up; `Stop all` always gives the port back.

## Get started

1. You need a rooted phone on Android 8 or newer, with a kernel that has USB configfs. The app
   checks it for you ([kernel requirements](kernel-patches/README.md)).
2. Install the APK from the [latest release](https://github.com/ravindu644/USB-Arsenal/releases/latest),
   grant it root, and let it install the backend.
3. Put an ISO or a disk image in `/sdcard/USB-Arsenal/Disks`, pick it in **Storage**, flip
   **Storage** on Home, press **Start** and plug the phone in.

A root shell does everything the app does with `usb-arsenal` ([usage](docs/usage.md)). Linux
boards, containers and the KernelSU module are in the [installation guide](docs/installation.md).

## Screenshots

<table>
  <tr>
    <td width="33%" align="center"><img src="docs/resources/readme/01-home.png" width="100%"><br>Home</td>
    <td width="33%" align="center"><img src="docs/resources/readme/02-storage.png" width="100%"><br>Storage</td>
    <td width="33%" align="center"><img src="docs/resources/readme/03-tether.png" width="100%"><br>Tether</td>
  </tr>
  <tr>
    <td width="33%" align="center"><img src="docs/resources/readme/04-keys-mouse.png" width="100%"><br>Keys + mouse</td>
    <td width="33%" align="center"><img src="docs/resources/readme/05-identity.png" width="100%"><br>Identity</td>
    <td width="33%" align="center"><img src="docs/resources/readme/06-themes.png" width="100%"><br>Themes</td>
  </tr>
</table>

> [!WARNING]
> USB Arsenal runs as root. Anyone who can write to a `/dev/hidg*` node can type on the computer,
> so the nodes stay `0660 root` unless you widen them. A profile can borrow a real vendor's USB IDs;
> that is your call.

## Documentation

| Page | What it covers |
|------|----------------|
| [Android app guide](docs/app.md) | Setup, every screen, keys and TalkBack. |
| [Recipes](docs/recipes.md) | Booting a PC from an ISO, a phone-hosted pen drive, Ventoy, a whole install. |
| [Installation](docs/installation.md) | The KernelSU module, a manual install, Linux boards. |
| [Command line reference](docs/usage.md) | Every `usb-arsenal` command and option, with examples. |
| [Tethering](docs/tethering.md) | NAT mode, OpenWrt gateway mode, the host side. |
| [Containers](docs/containers.md) | Running USB Arsenal inside a container. |
| [Identity profiles](docs/identity.md) | Vendor and product IDs, names, serial, defaults. |
| [Kernel requirements](kernel-patches/README.md) | Kernel options and the patches, by feature. |
| [Troubleshooting](docs/troubleshooting.md) | Symptoms, causes and fixes. |

Developer notes (architecture, kernel research, the design language, roadmap) live in
[docs/developer](docs/developer/).

## Credits

- The Linux USB gadget subsystem: `f_mass_storage`, `f_hid`, `f_ncm`, `f_rndis` and configfs
  do the real work.
- DriveDroid, which showed a phone can boot a PC.
- [libinput](https://gitlab.freedesktop.org/libinput/libinput), whose tap, scroll and gesture
  rules the touchpad follows.
- [Jersey 10](https://fonts.google.com/specimen/Jersey+10),
  [Silkscreen](https://fonts.google.com/specimen/Silkscreen) and
  [VT323](https://fonts.google.com/specimen/VT323), the app's faces, under the
  [SIL Open Font License 1.1](https://scripts.sil.org/OFL).

## License

[GNU General Public License v3.0](./LICENSE). Copyright (C) 2026 [ravindu644](https://github.com/ravindu644).
