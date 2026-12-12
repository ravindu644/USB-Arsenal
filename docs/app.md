# Android app guide

The app turns your phone into USB devices for a computer: drives that hold ISOs and disk images,
a network adapter that shares the phone's internet, and a keyboard and mouse. It drives the
`usb-arsenal` backend through root, so everything here can also be done from a root shell
([command line reference](usage.md)). For step-by-step projects, such as booting a PC from an
ISO, see the [recipes](recipes.md).

## What you need

- A rooted phone on Android 8.0 or newer. KernelSU is recommended.
- A kernel with USB configfs. You don't have to check this yourself: the app checks it before it
  installs anything ([kernel requirements](../kernel-patches/README.md)).

## Install and first launch

Download `usb-arsenal-v<version>-<hash>.apk` from the
[latest release](https://github.com/ravindu644/USB-Arsenal/releases/latest) and install it. A
newer build always installs over an older one.

The first launch walks you through four steps:

1. **Root.** Grant root when your root manager asks. If you denied it, grant it in the manager
   and reopen the app.
2. **Controller.** Shown only on a phone with more than one USB controller. Pick the one your
   cable is in; each one says whether a computer is using it. You can change it later in Settings.
3. **Check.** The app tests your kernel. A `missing` or `caveat` line says what you lose without
   it. A phone that cannot run USB Arsenal at all stops here, with the reason.
4. **Backend.** Installs the `usb-arsenal` binary and a small boot module. If the module brings
   a new SELinux rule, the app asks you to reboot once.

## Home

<p align="center">
  <img src="resources/readme/01-home.png" width="30%">
</p>

One row for each function: **Storage**, **Tether** and **HID**. Tap a row to open its screen.

While the port is with Android, the switches pick what to start: flip on everything the
computer will need, then press **Start** in the bottom bar. They all start together, so the
computer sees the phone plug in once. The rows you picked say **not started** until then.

Once the computer sees USB Arsenal, a switch starts or stops its function straight away, with
what that screen has set up. Adding or removing one makes the computer see the phone unplug and
plug back in, every drive with it. So while a drive is in use, the app asks first: a computer
running a system from that drive would crash. Pick everything before you press Start, and
you will not need to.

The bar at the bottom says who holds the USB port: **Port with Android** (normal phone USB,
with ADB and file transfer), **Bound** while the computer sees USB Arsenal, or **Applying**
while a change is made without unplugging anything. **Stop all** turns everything off and gives
the port back to Android. It is always safe to press.

## Storage

<p align="center">
  <img src="resources/readme/02-storage.png" width="30%">
</p>

Storage makes the phone look like a USB drive, a CD or a DVD to the computer.

- **Files** lists the images in `/sdcard/USB-Arsenal/Disks`: files ending in `.iso`, `.img`,
  `.bin`, `.raw`, `.ima` or `.dd`. Tap one to load it.
- **The LUN strip** (`0`, `+`) adds more drives, up to eight. The computer sees each one as a
  separate drive. The eject key on a drive's card empties it.
- **Pick image** opens Android's file picker. Some pickers don't give the app a real file path;
  if yours doesn't, copy the image into the Disks folder instead.
- **Create** makes a new, empty image: give it a name and a size. With **Sparse** on, the image
  takes no space until the computer writes to it, and it is made at once. With Sparse off, the
  whole size is written out first.

**Mode** sets what the computer sees. Leave it on `auto` unless you know you need another one:

| Mode | The computer sees | Use it for |
|---|---|---|
| `auto` | a disk if the image has partitions, otherwise a CD or a DVD | almost everything |
| `cd` | a read-only CD-ROM, up to 2.36 GB | older PCs that won't boot a DVD |
| `dvd` | a read-only disk with 2048-byte sectors, any size | big plain ISOs, such as Windows installers |
| `disk` | a read-only disk | USB images you don't want changed |
| `rw` | a writable disk | a pen drive the computer can format and fill |

The line under the modes says what the chosen mode does, and warns when a CD image is too big for
`cd`. [The command line reference](usage.md#storage) has the details.

If you change a drive while the computer already sees it, Back asks you to **Apply** (load your
changes) or **Discard** (put your picks back). Most changes load in place. A new drive, a new
type, or a drive the computer holds locked replugs the phone, and a system the computer booted
from one of its drives stops.

## Tether

<p align="center">
  <img src="resources/readme/03-tether.png" width="30%">
</p>

Tether gives the computer the phone's internet over the cable. The chain at the top shows the
path: **Host**, then **Phone**, then the **Upstream** the internet leaves by, with the data sent
(**Tx**) and received (**Rx**).

Under **Configure**:

- **NCM** or **RNDIS**: leave it on NCM. RNDIS is for Windows 7 and 8, and for phones whose
  kernel can't run NCM safely (the app picks it for you there).
- **DHCP and NAT**: on, the computer gets an address and internet automatically. Off, it only
  gets a link to the phone, with no internet.
- **Address**, **DNS** and **Upstream**: the phone's address on the link, the DNS servers the
  computer is given, and which connection to share (`auto` picks one for you).
- **Gateway**: with [Droidspaces](https://github.com/ravindu644/Droidspaces-OSS) installed, hands
  the link to one of its running containers, such as OpenWrt, which then acts as the computer's
  router. Pick the **Container** and the interface name inside it.

Changed while tethering runs, Back asks you to **Apply**. Turning **DHCP and NAT** on or off, or
another **Upstream**, applies on the same link: every drive stays. NCM against RNDIS, or a new
address, DNS or gateway while the computer is online, replugs the phone so the computer asks for
a new address: it loses every drive for a moment, and a system it booted from one stops. Tails
powers off when that happens, since it takes a missing boot drive as its emergency shutdown.

[Tethering](tethering.md) explains both modes and what to do on the computer.

## HID: keyboard and mouse

HID makes the phone a keyboard and a mouse for the computer. Its screen sets the **Interval**
(how often the computer reads the keyboard; shorter is faster) and opens two pages. If the line
says `fixed by this kernel`, your kernel can't change it.

**Keyboard and mouse**

<p align="center">
  <img src="resources/readme/04-keys-mouse.png" width="30%">
</p>

- **Mouse** tab: a touchpad that works like a laptop's (tap to click, two- and three-finger taps,
  tap-and-drag, two-finger scroll, pinch), a scroll strip, and **L M R** buttons. **Speed** and
  **Natural scroll** are under it. The full-screen key turns the whole phone into a touchpad in
  landscape.
- **Keys** tab: F1 to F12, the editing, modifier and arrow keys, and a **Type** box. What you
  type there is typed on the computer.
- A gamepad works too: the left stick moves the pointer, and A and X click.

**Quacky** runs a script that types for you, such as a whole OS install
([Quacky's language](https://github.com/ravindu644/Quacky/blob/main/docs/language.md)).

- **Edit** tab: write a script. **File** opens your scripts, kept in
  `/sdcard/USB-Arsenal/Scripts`; **New** starts one and **Save as** saves a copy.
- **Run** tab: **Dry run** shows what would be typed without typing it; **Run** types it on the
  computer (HID must be on); **Stop** halts it. **Options** sets the speed (Normal, Fast, Ultra),
  the pause between keys, and which keyboard to type to.

## Log

Everything the backend did, from the app or a root shell, with what each command printed, in
time order. It is kept across launches. **Copy logs** copies it, for a bug report; **Clear**
empties it.

## Settings

<p align="center">
  <img src="resources/readme/05-identity.png" width="30%">
  <img src="resources/readme/06-themes.png" width="30%">
</p>

- **Identity: Profile** opens Identity, where you choose how the phone names itself to the
  computer: product and maker names, serial, USB IDs and power. Profiles live in
  `/sdcard/USB-Arsenal/Profiles` ([identity profiles](identity.md)).
- **USB: Controller**, on phones with more than one. It can only change while everything is off.
- **Backend**: **System path** puts `usb-arsenal` on the PATH of root shells, from the next boot.
  **Requirements** runs the kernel check again, after a kernel update for example. **Reinstall**
  installs the backend again.
- **App**: **Motion**, **Haptics**, and the **Theme**: eleven two-colour LCD looks, Amber by
  default.
- **Credits** and **About**: the fonts and the touchpad's gesture rules, the version, and the
  source code.

## Without touch

Every screen works with a keyboard, a D-pad or a gamepad: Tab or the D-pad moves, Enter or A
presses, Back, Escape or B goes back, and L1 and R1 step through the focused segments. TalkBack
reads each control by name and state. The app follows the system's font size and its "Remove
animations" setting.

## Where the data is

- **Your files** are in `/sdcard/USB-Arsenal`: images in `Disks`, identity profiles in
  `Profiles`, Quacky scripts in `Scripts`.
- **The backend** keeps everything else in `/data/local/USB-Arsenal`: the binary in `bin/`, the
  log in `Logs/`, and in `Gadget/` the setup each screen edits. The command line edits the same
  setup, so clearing the app's data or reinstalling it loses nothing.

## If something goes wrong

Press **Stop all**: it turns everything off and gives the USB port back to Android. Then look in
the **Log**, and see [troubleshooting](troubleshooting.md). If Home's bottom bar says
`no answer from usb-arsenal`, the backend did not answer three times in a row; the screen keeps
showing what it last knew.

---

Previous: [Installation](installation.md) | Next: [Recipes](recipes.md)
