# Command line reference

This page is the `usb-arsenal` command line, for root shells, scripts, Linux boards and
containers. Using the app instead? See the [Android app guide](app.md); for step-by-step
projects, the [recipes](recipes.md).

On Android the binary is `/data/local/USB-Arsenal/bin/usb-arsenal`. The app's **System path**
setting, or the KernelSU module, puts it on the PATH of root shells so `usb-arsenal` works
anywhere. On Linux, see the [installation guide](installation.md). Run it as root: without
root, `check` reports it missing and commands that change the gadget refuse.

```
usb-arsenal [--udc NAME] [-v] <command> [<action>] [options] [args]
```

Every command explains itself: `usb-arsenal <command> --help`, `usb-arsenal help <command>` and
a bare `usb-arsenal <command>` all print the same page, with examples. A command's options may
come before or after its action.

| Global option | Meaning |
|---|---|
| `--udc NAME` | The USB device controller to use. Only needed when `/sys/class/udc` lists more than one. `dummy_udc.*` (built into every GKI kernel) is used only when this names it. |
| `-v`, `--verbose` | Debug output |
| `-h`, `--help`, `-V`, `--version` | Help, version |

## Commands

| Command | What it does |
|---|---|
| `check` | Reports what this kernel can do. |
| `status` | Shows what is live: drives, HID nodes, the tether link. |
| `stop` | Turns everything off and gives the USB port back. |
| `start` | Starts several functions in one replug: [start](#start). |
| `storage` | Serves ISOs and disk images as drives: [storage](#storage). |
| `hid` | Adds a keyboard and a mouse: [hid](#hid). |
| `tether` | Gives the host a network over USB: [tether](#tether). |
| `setup` | Shows or changes what each function starts with: [setup](#setup). |
| `identity` | Picks the profile the host sees: IDs, names, serial, defaults: [identity](#identity). |
| `help`, `version` | Help for a command, and the version. |

## How it works

- **One gadget, three parts.** `storage`, `hid` and `tether` each add or remove their part of
  one USB gadget, so they run together. Adding or removing a part re-plugs the gadget for a
  moment; the host sees it come back with the other parts intact, but a system it booted from a
  drive stops. [start](#start) adds several parts in one re-plug. Removing the last part gives
  the USB port back to Android.
- **What each function starts with is saved.** A `start` with arguments saves them into the
  setup, a bare `start` runs what is saved, and `apply` brings what runs in line with it. The
  app edits the same setup, so a setup made on either side is there for the other.
- **Defaults come from the active [identity profile](identity.md).** An option on the command
  line wins over it.

## check, status, stop

```sh
usb-arsenal check     # what this kernel can do; MUST HAVE lines block every command
usb-arsenal status    # what is live: storage images, HID nodes, the tether link
usb-arsenal stop      # everything off, the port back to its owner
```

`stop` is safe at any time, any number of times. It is also the recovery path: if a command was
killed half-way, or the phone lost power, `stop` finishes the job.

`check --json` and `status --json` print the same as JSON, for programs: see
[JSON output](#json-output).

## start

```sh
usb-arsenal start storage tether hid    # each from its setup, one replug
```

Starting a function while others run re-plugs the whole device: the host loses every drive
for a moment, and a system it booted from one of them crashes. `start` adds every function it
names in one go, so start together what you will need together. Each starts from its
[setup](#setup), as its own bare `start` would. What can be checked is checked before the
port is touched, so a missing image or no NAT changes nothing. Tethering's network interface
only exists once the port is bound: if it cannot be used from here (inside a container with
its own network namespace), tethering is taken out again, one more replug.

A function that already runs is left as it runs (`<function> apply` brings it to its setup).
Tethering that runs without its network side (`tether_net=0`) is left alone too; set
`tether_net=1` and apply to add it.

## setup

```sh
usb-arsenal setup show [--json]                # every key: as set up, and as the last start used
usb-arsenal setup set KEY=VALUE ...            # change the setup; a bad value changes nothing
usb-arsenal setup reset [storage|tether|hid]   # back to the defaults
usb-arsenal setup revert [storage|tether|hid]  # back to what runs
```

| Key | Value |
|---|---|
| `udc` | the controller every command uses when `/sys/class/udc` lists more than one; stands in for `--udc` |
| `storage_lun0` to `storage_lun7` | `MODE:PATH` for each drive, mode `auto`, `cdrom`, `dvd`, `disk` or `rw`; empty: no drive |
| `tether_function` | `ncm` or `rndis`; empty: the profile's |
| `tether_gateway` | a Droidspaces container's name; empty: no gateway |
| `tether_gateway_iface` | the cable's name inside the container; empty: `usb0` |
| `tether_net` | `0` for `--no-net`, else `1`; ignored with a gateway |
| `tether_address`, `tether_dns`, `tether_upstream` | as the options; empty: the profile's |
| `hid_interval` | 1 to 255; `0`: the kernel's default |

The setup is `<workspace>/Gadget/setup.conf`: `key=value` lines with `#` comments, the identity
profile's format. Next to it the backend keeps `running.conf`, the same keys as the last
successful start of each function (cleared when the function stops, and after a reboot). A
start with arguments merges them into the setup first; `storage eject` clears that LUN in both.

## storage

```sh
usb-arsenal storage start [--mode MODE] [--lun N] IMAGE
usb-arsenal storage start [--lun N] [--mode MODE] IMAGE [--lun N] [--mode MODE] IMAGE ...
usb-arsenal storage start                  # every drive the setup holds, in one replug
usb-arsenal storage apply                  # the drives to the setup, LUN by LUN
usb-arsenal storage eject [--lun N]
usb-arsenal storage stop
```

| Option | Meaning |
|---|---|
| `-m`, `--mode MODE` | how the host sees the image, below; default `auto` |
| `-l`, `--lun N` | the drive, 0 to 7; default 0. Each LUN is a separate drive on the host |

| Mode | The host sees |
|---|---|
| `auto` (default) | a disk if the image has an MBR or GPT (hybrid Linux ISOs, USB images); otherwise a CD-ROM, or `dvd` when the image is over the CD-ROM limit |
| `cdrom` | a read-only CD-ROM: plain ISO9660/UDF images boot this way |
| `dvd` | a read-only disk with 2048-byte sectors: plain ISOs of any size, such as Windows ISOs |
| `disk` | a read-only disk |
| `rw` | a writable disk: a pen drive the host can write to |

An image whose name starts with `-` goes after `--`: `storage start -- -old.iso`. The setup's
`storage_lunN` paths are absolute and never read as options.

### Several drives

- **Several drives in one `start`:** up to eight IMAGEs, each after its own `--lun` and `--mode`,
  and the host sees all of them in one re-plug instead of one per drive. An IMAGE with no
  `--lun` takes the LUN after the one before it (the first takes 0):

  ```sh
  usb-arsenal storage start Win11.iso --mode rw pendrive.img   # LUN 0 and LUN 1
  ```
- **One file, two drives:** allowed only while both are read-only. The host caches each drive
  on its own, so a writable one would corrupt what the other shows; `start` refuses it.

### Swapping and ejecting

- **`start` on a live LUN** swaps the image in place, like changing a disc.
  - A change between disk, `dvd` and CD-ROM re-plugs the gadget, because a host only reads the
    device type and sector size when it enumerates or sees a new disc.
  - If the host has locked the drive, `start` also re-plugs, which releases the lock.
- **`eject`** empties one LUN in place; the host sees the medium go, and the drive stays. Before
  kernel 6.6 a host's lock makes that fail, so `eject` re-plugs to release it, as `start` does.
- **`apply`** decides against the kernel: a LUN the setup dropped is ejected in place, a LUN
  whose setup changed since it started (or whose medium the host ejected) is loaded, a LUN
  already serving the setup's file in its mode is left alone, and with nothing set up storage
  stops. Several images on live LUNs of the same type are swapped in place in one go.

A swap whose new medium the kernel refuses puts the old one back. A host that holds a drive
locked (before 6.6, which has `forced_eject`) is released by one replug for every LUN together,
and every eject of one command shares a 5 s wait, so `start`, `apply` and `eject` finish well
inside a client's 30 s timeout.

### Big ISOs: CD-ROM and dvd mode

**CD-ROM mode stops at about 2.36 GB.** The kernel cuts larger images off and the host reads a
truncated disc; USB Arsenal warns (unless the kernel carries the DVD patch from
`kernel-patches/`). `dvd` mode has no limit, and auto mode picks it for a big plain ISO:

- The image goes behind a read-only loop device with 2048-byte blocks. The loop detaches by
  itself on eject, swap or stop.
- UEFI firmware boots it through El Torito, and Windows finds its UDF volume because the
  sectors are the size UDF expects. Verified with a 4.9 GB WinPE 11 ISO.
- It needs kernel 4.14 or newer, and on Android an SELinux rule that lets the kernel read loop
  devices. The module loads that rule at boot; with the bare binary, run
  `ksud sepolicy patch "allow kernel loop_device blk_file { open read getattr ioctl }"`
  (Magisk: `magiskpolicy --live "..."`). Without it, `storage` refuses instead of serving a disk
  the host cannot read.
- It depends on the firmware. A 2021 MSI laptop's UEFI booted it; a 2012 Samsung NP300E did not
  even list it, in UEFI or legacy mode. A BIOS boots a USB disk from its MBR, which a plain ISO
  does not have, and older firmware may not take 2048-byte sectors on a disk. For older PCs, use
  `--mode cdrom` on a kernel with `kernel-patches/4.14/0004` to `0006` (or `6.12/0001`), which
  booted both laptops.

### Images and SELinux

On Android, an image the kernel may not read gets relabelled. Files in a container or in
`/data/local/tmp` carry an SELinux label the kernel's mass-storage thread cannot read, so USB
Arsenal relabels them to the label `/sdcard` files use, and says so.

### A blank pen drive

`truncate -s 4G pendrive.img`, then `usb-arsenal storage start --mode rw pendrive.img`, and
format it from the host. To put a boot menu of ISOs on it, see
[Ventoy](recipes.md#boot-many-isos-with-ventoy).

## hid

```sh
usb-arsenal hid start [--perm MODE] [--group GROUP] [--interval N]
usb-arsenal hid apply                      # restart with the setup's interval if it changed
usb-arsenal hid stop
usb-arsenal hid write NODE SIZE            # stdin's reports onto NODE, never blocking
```

| Option | Meaning |
|---|---|
| `-p`, `--perm MODE` | octal permissions for the nodes; default `0660` |
| `-g`, `--group GROUP` | group owning the nodes, a name or a GID (a number on Android) |
| `-i`, `--interval N` | keyboard poll interval, 1 to 255; needs the f_hid patch |

`start` adds a boot-protocol keyboard and a 5-button mouse with a wheel and a horizontal wheel,
then prints which `/dev/hidgN` is which. The numbers depend on what else the kernel has;
Android's own HID function may already hold `hidg0`.

| Device | Report |
|---|---|
| keyboard | 8 bytes: modifiers, 0, then up to six HID key codes |
| mouse | 5 bytes: buttons, X, Y, wheel, pan (signed) |

```sh
printf '\0\0\x04\0\0\0\0\0' > /dev/hidg0   # press 'a'
printf '\0\0\0\0\0\0\0\0' > /dev/hidg0     # release
printf '\0\x0a\0\0\0' > /dev/hidg1         # mouse 10 px right
```

### Interval

`--interval` is saved as the setup's `hid_interval`; a bare `start` uses it. On a running HID a
`start` that asks for another interval fails, since the interval only changes with a restart:
`hid apply` does that in one replug and leaves the other functions bound.

Where the kernel has the `interval` attribute, every start writes it to both functions: the asked
value to the keyboard, and `4` (1 ms at high speed, f_hid's own default) to the mouse and to a
keyboard without `--interval`. Leaving it unwritten would not give the default: the first version
of the f_hid patch kept the last value in descriptors every function shares, and mainline's
`interval` (6.x) takes `0` as a real bInterval of 0, which a host drops.

### Who can type

The nodes are `0660 root` by default, or the profile's `hid_perm` and `hid_group`. `--perm` and
`--group` widen that for as long as HID runs: a later bare `start` or `apply` keeps them,
`hid stop` and `stop` drop them, and the access is re-applied each time the gadget re-plugs.
Anyone who can write a node can type on the host.

### For programs: hid write

`hid write NODE SIZE` is the writer a program keeps open on a node: it reads stdin in reports of
`SIZE` bytes (1 to 64, short reads joined), and writes each to `NODE`, which must be a character
device, opened non-blocking. f_hid sends one report per write. While the host is not reading
(asleep, or slower than the reports come), only the newest unsent report is kept and it goes out
as soon as the node is writable again: the host always ends in the latest state and never gets
a backlog replayed. A report that a newer one replaces before the host took it is never sent, so
a key press needs its own poll interval before its release. It exits `0` at the end of stdin once
the last report went out (it waits a second at most), and `1` with a message when the host did
not take it, when the node cannot be opened, or when a write fails with anything but `EAGAIN`
(`ESHUTDOWN` once the host has gone). It takes no lock.

Every re-plug and every `stop` kills whatever holds one of our nodes open, `hid write` included,
since an open node across an unbind panics many kernels (the f_hid patches in
[kernel-patches/README.md](../kernel-patches/README.md)). A program that keeps a node open opens
it again once the gadget is back.

## tether

```sh
usb-arsenal tether start [--rndis | --ncm] [--address CIDR] [--dns IP[,IP]] [--upstream IFACE]
usb-arsenal tether start --gateway CONTAINER [--gateway-iface IFACE]
usb-arsenal tether start --no-net
usb-arsenal tether start                   # with the setup's options
usb-arsenal tether apply                   # restart with the setup if it changed
usb-arsenal tether stop
```

`apply` restarts only the network side, and the host keeps every drive, when nothing the host
holds goes stale: DHCP and NAT turned on or off (`tether_net`, the link goes down while off), a
new upstream, a new name for the gateway's cable. A host asks for a new lease only when it sees
the device again, so NCM against RNDIS, or a new address, DNS or gateway while the host is
served, re-plugs the device, every function with it.

| Option | Meaning |
|---|---|
| `--rndis`, `--ncm` | the network function. NCM works out of the box on Windows 11, macOS and Linux; RNDIS is for Windows 7 and 8. RNDIS is picked automatically where NCM is missing |
| `-a`, `--address CIDR` | this side's address; default `192.168.42.129/24`. The host is offered the next address |
| `-d`, `--dns IP[,IP]` | DNS servers handed to the host; default `1.1.1.1,8.8.8.8` |
| `-u`, `--upstream IFACE` | share this interface instead of the one detected automatically (`wlan0`, `rmnet_data0`) |
| `--no-net` | only add the network function: no address, DHCP or NAT, for bringing your own setup. Forgets a saved gateway |
| `-G`, `--gateway NAME` | gateway mode: hand the link to a Droidspaces container (OpenWrt), which provides DHCP and NAT on its end |
| `--gateway-pid PID`, `--gateway-netns PATH` | the same, for any container, by its init pid or a network namespace file |
| `--gateway-iface IFACE` | the cable's name inside the container; default `usb0` |
| `-f`, `--foreground` | keep the network side in the foreground instead of as a daemon |

Every option but `--gateway-pid`, `--gateway-netns` and `--foreground` is saved into the setup;
a bare `start` runs it.

The host gets a network adapter, an address by DHCP and a route out through the phone's
connection, plus IPv6 by SLAAC from `fd75:7361::/64` where the kernel has IPv6 NAT.
[Tethering](tethering.md) covers both modes and the host side.

## identity

```sh
usb-arsenal identity generate ~/my.conf     # every setting, with its default
usb-arsenal identity set ~/my.conf          # make it active
usb-arsenal identity show [--json]
usb-arsenal identity show [--json] FILE...  # what each file gives, read as `set` reads it
usb-arsenal identity unset
```

`identity show` names a profile whose file has gone: `Profile: /path/x.conf (missing)`, then the
built-in values in force. [Identity profiles](identity.md) lists every key.

## JSON output

For programs, such as the app. Each prints one JSON object (or array) and exits with the same
code as the text form.

### check --json

Each key (`root`, `configfs`, `udc`, `gadget`, `mass_storage`, `cdrom`, `hid`, `hid_interval`,
`ncm`, `rndis`, `nat`, `nat6`) is `1` (ok), `0` (missing) or `-1` (works with caveats), plus
`version`, `udc_name` and `requirements_met`. `hid_interval` says whether `hid --interval` takes
(the f_hid patch in [kernel-patches/README.md](../kernel-patches/README.md)); it is `0` whenever
`hid` is.

### status --json

The live gadget, every key always present:

| Key | Value |
|---|---|
| `version`, `udc`, `udc_state` | the binary's version, the controller, its state (`configured`, `not attached`, ...) |
| `bound` | `1` while our gadget holds the controller, `0` when it is with its owner |
| `speed` | what the host negotiated, the UDC's `current_speed` (`full-speed`, `high-speed`, `super-speed`, ...); empty while not bound. The text form adds it to the `Controller:` line |
| `storage` | one object per LUN: `lun`, `file`, `mode` (`cdrom`, `dvd`, `disk`, `rw`), `access` (`ro`, `rw`); an ejected LUN has empty strings |
| `hid` | one object per node: `function` (`keyboard`, `mouse`), `node` (`/dev/hidgN`, empty until it appears), `interval` (the poll interval exponent it runs with, `4` (1 ms) by default; `-1` where the kernel has no control for it) |
| `tether` | `null`, or `function` (`ncm`, `rndis`), `iface`, `running` (the network side is up), `address`, `ipv6`, `upstream`, `gateway` (`1` in gateway mode), `gateway_container`, `gateway_iface`, `gateway_waiting` (the container is not running yet), `tx_bytes` and `rx_bytes` (what the phone's end of the link has sent and received, `-1` when unread) |
| `boot_id` | this boot's id, so a reader never takes a status from before a reboot as live |
| `setup`, `running` | every key of the [setup](#setup), as set up and as the last successful start of each function used; `running` is empty for a function that is off |
| `pending` | `storage`, `tether`, `hid`: `1` when the function is linked and its setup differs from what started it (an empty value is compared as the profile's), so `<function> apply` would change something |
| `replug` | `tether`: `1` when applying tether's pending setup would re-plug the device, `0` when it would restart only the network side (see [tether](#tether)) |

### identity show --json

```json
{"profile":"/sdcard/x.conf","missing":"","keys":{"id_vendor":"0x1d6b",...}}
```

`profile` is the active profile (empty for the built-in defaults), `missing` is the path a
dangling link names, and `keys` holds every key with the value in force, `""` for a derived one.
With FILEs it prints an array, one object per FILE: `{"path":"<realpath>","errors":N,"keys":{...}}`.
Each FILE goes through the loader `identity set` uses, so `0104` is octal as C reads it,
` key = v` spacing works, and a missing or bad key comes back at its default; `errors` counts the
bad lines (`-1`: the file cannot be read, and the exit code is `1`). Values are printed one way:
IDs as `0x%04x` (`0x0104`), `max_power` and `hid_group` in decimal, `hid_perm` in octal with a
leading `0` (`0660`), strings as they are.

## Examples

```sh
# What can this kernel do?
usb-arsenal check

# Boot a PC from an ISO; auto mode picks the drive type
usb-arsenal storage start /sdcard/USB-Arsenal/Disks/debian.iso

# Drives, network, keyboard and mouse from the setup, in one re-plug
usb-arsenal start storage tether hid

# A Windows installer and a writable pen drive, as two drives in one re-plug
usb-arsenal storage start Win11.iso --mode rw pendrive.img

# Swap the disc in drive 0, then empty it
usb-arsenal storage start --lun 0 ubuntu.iso
usb-arsenal storage eject --lun 0

# Share the phone's Wi-Fi with the host
usb-arsenal tether start --upstream wlan0

# Let an OpenWrt container be the host's router
usb-arsenal tether start --gateway OpenWrt

# A keyboard and a mouse; the output names the nodes
usb-arsenal hid start

# Change the saved setup, then bring the running drives in line with it
usb-arsenal setup set storage_lun1=rw:/sdcard/USB-Arsenal/Disks/pendrive.img
usb-arsenal storage apply

# Everything off, the port back to Android
usb-arsenal stop
```

## Where things are

Everything USB Arsenal keeps lives in its workspace: `/data/local/USB-Arsenal` on Android,
`/var/lib/USB-Arsenal` on Linux and in containers. The log is `Logs/usb-arsenal.log`, and the
setup is in `Gadget/`. [Containers](containers.md#the-workspace) lists every folder.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | done |
| 1 | it failed: a missing kernel feature, a refused write, a busy port |
| 2 | usage error: unknown command, action or option, or a bad value |

---

Previous: [Recipes](recipes.md) | Next: [Tethering](tethering.md)
