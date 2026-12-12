# Recipes

Things to do with USB Arsenal, step by step. Each one assumes the app is installed and its setup
finished ([Android app guide](app.md)). Each recipe ends with the same thing done from a root
shell, for scripts and Linux boards.

## Boot a computer from an ISO

Use your phone as the USB stick that installs or rescues a PC.

**1. Put the ISO on the phone.** Copy it into `/sdcard/USB-Arsenal/Disks`. Any Linux ISO, a
Windows installer or a rescue image works.

**2. Load it.** Open **Storage**, tap the ISO under **Files**, and leave **Mode** on `auto`. Auto
reads the image and picks the right drive type for it.

**3. Turn it on.** On **Home**, flip **Storage** on and press **Start**, then plug the phone into
the computer.

**4. Boot from it.** Restart the computer and open its boot menu. The key is shown for a moment
at power-on, usually F12, F11, F9 or Esc. The phone is listed by the image's name, its first 16
characters (`debian-12.8.0-am` for `debian-12.8.0-amd64-netinst.iso`). Pick it.

**5. Give the port back.** When you're done, press **Stop all** on Home, so the phone's own USB
(ADB, file transfer) works again.

If the computer doesn't list the phone:

- **An older PC** may not boot a `dvd` drive. Set **Mode** to `cd` instead. A `cd` image over
  2.36 GB needs a kernel patch ([kernel requirements](../kernel-patches/README.md)).
- **An ISO with no 64-bit UEFI loader** (TinyCore's 32-bit CorePlus, for one) cannot boot under
  UEFI. Switch the PC to legacy (CSM) boot, or use a 64-bit ISO.

From a root shell:

```sh
usb-arsenal storage start /sdcard/USB-Arsenal/Disks/debian.iso
usb-arsenal stop
```

## Install a computer from your phone

A pen drive, a keyboard and a network cable in one USB cable. Plug the phone into a machine that
has a screen and nothing else:

1. **Storage** serves the installer ISO, and the machine boots from it (the recipe above).
2. **HID** types into the installer: by hand from **Keys + mouse**, or from a
   [Quacky](https://github.com/ravindu644/Quacky) script that runs the whole install.
3. **Tether** puts the installer online through the phone, for its packages and updates.

Pick all three on **Home** and press **Start** once, before the machine boots. Turning tether or
HID on later re-plugs the phone: the machine loses its drive for a moment, and the installer it
booted from it stops. The app asks before it does that.

From a root shell, save the ISO in the setup and start all three in one go:

```sh
usb-arsenal setup set storage_lun0=auto:/sdcard/USB-Arsenal/Disks/debian.iso
usb-arsenal start storage tether hid
```

## A pen drive that lives on your phone

**1. Make the image.** In **Storage**, tap **Create**. Name it, pick a size, and leave
**Sparse** on so it takes no space until files go in.

**2. Load it writable.** Tap it under **Files** and set **Mode** to `rw`.

**3. Plug in and format.** Flip Storage on, press **Start** and plug the phone in. The computer sees a new, empty
drive; format it there (exFAT works on Windows, macOS and Linux). From then on it behaves like
any pen drive.

Don't open or change the image on the phone while the computer has it: the two would overwrite
each other's changes.

From a root shell:

```sh
truncate -s 8G /sdcard/USB-Arsenal/Disks/pendrive.img
usb-arsenal storage start --mode rw /sdcard/USB-Arsenal/Disks/pendrive.img
```

## Boot many ISOs with Ventoy

[Ventoy](https://github.com/ventoy/Ventoy) puts a boot menu on a pen drive: copy ISOs onto it,
and pick one at boot. It installs onto a USB Arsenal pen drive like onto any other, and it needs
no kernel patch, since the phone only serves a plain disk.

**1. Make a pen drive** big enough for your ISOs, as in the recipe above (32 GB, Sparse on).

**2. Install Ventoy from the computer.** Run Ventoy's installer and choose the drive named
after the image you made. Check the size before you press install:
Ventoy erases the drive it installs to, and you don't want that to be the computer's own disk.

**3. Copy ISOs** onto the drive's `Ventoy` partition, like onto any pen drive.

**4. Boot.** Restart into the boot menu, pick the phone, then pick an ISO from Ventoy's menu.

Use **Ventoy 1.1.17**, or a release newer than 1.1.18. Ventoy 1.1.18 stops some images with
`unaligned pointer`, a bug in Ventoy's own GRUB
([ventoy/Ventoy#3772](https://github.com/ventoy/Ventoy/issues/3772)) that is fixed but not yet
released. Ventoy 1.1.17 booted the Tails 7.18 image on a 2021 MSI laptop's UEFI.

When to skip Ventoy and load the ISO directly instead (the first recipe):

- **Secure Boot.** The ISO's own signed loader boots with no Ventoy in between, so there is no
  key to enrol.
- **No copying.** Any ISO already in the Disks folder is one tap away.
- **Not booting.** A running computer that wants a disc in a drive gets one.

---

Previous: [Android app guide](app.md) | Next: [Command line reference](usage.md)
