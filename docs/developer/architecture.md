# Architecture

USB Arsenal drives the kernel's USB gadget subsystem through configfs and sysfs, and
nothing else. The kernel implements every USB function; the code here creates
functions, writes their attributes, links them into a config, binds the gadget to the
controller, and always hands the controller back. Research behind the decisions is in
[research/](research/), and progress is in [ROADMAP.md](ROADMAP.md).

## Source layout

| File | Role |
|---|---|
| `src/include/usbarsenal.h` | the one header every `.c` includes; `include/net/net.h` is the public net API |
| `src/main.c` | global options, command table, help |
| `src/gadget.c` | the gadget core: open, begin, add, commit, teardown, hand-back |
| `src/check.c` | capability probing, `check`, the NCM safety rule |
| `src/config.c` | profiles: loader, `generate`, `set`, the active profile |
| `src/utils.c` | logging, file and process helpers, workspace paths, fd passing |
| `src/gadgets/storage/`, `hid.c`, `tether/` | the three commands; `storage/image.c` gets an image ready for the kernel, and `tether/` splits into `routed.c`, `gateway.c` and `monitor.c` |
| `src/net/` | lifted from Droidspaces under its own names: `nl/` (netlink), `ipt/` (iptables), `dhcp/` (DHCP and RA); `uplink.c` and `netns.c` build on its old `network.c` |
| `module/` | the KernelSU/Magisk module (`make module`) |
| `kernel-patches/<version>/` | `git format-patch` exports of kernel fixes |

## The gadget core (`src/gadget.c`)

Every command follows the same steps: `ua_gadget_open` → `begin` → `add` (one or more
functions, attributes written while unlinked) → `commit`. Failures go to `teardown`.
- **`open`:**
  - finds configfs (mounting it and loading `libcomposite` if needed);
  - picks the UDC (one is used automatically; more than one needs `--udc`);
  - decides whether Android owns the controller, from the kernel (`g1` plus
    `/sys/class/android_usb`), not from `/system`, so it also works inside a container;
  - picks the backend;
  - where `/sys/class/android_usb` exists, creates `usb_arsenal` once and keeps it (the
    stock Samsung ENOMEM detector below). Elsewhere it creates nothing: `status` opens
    the gadget on every read, and a mkdir and rmdir there would race a command's
    `build_skeleton`; `begin` makes the directory.
- **`begin`:**
  - enters the critical section: the stop signals are held, and a flock on
    `Gadget/lock` serialises concurrent commands;
  - on the first take, writes the hand-back record, `Gadget/handoff`, and fsyncs it
    *before* the controller changes hands;
  - releases Android: `setprop sys.usb.config none` where the property service exists,
    then unbinds `g1` by hand if it is still bound;
  - on later calls, it only unbinds.
- **`commit`:**
  - links every `<type>.ua*` function;
  - binds;
  - raises the pullup (below);
  - waits for `configured`;
  - re-applies the HID permissions, still inside the critical section, so a client
    hangup's SIGTERM never lands between a chown and its chmod.

  A link failure fails the commit; no functions left means `teardown`.
- **`teardown`:**
  - stops the tether daemon;
  - unbinds and removes everything of ours;
  - restores the previous owner: the saved `sys.usb.config`, or `g1` rebound by hand
    once its functions are linked, never racing init.

  The hand-back record is deleted only once Android's gadget is really bound again, so a
  failed restore leaves it for the next `stop`.
- **Boot marker:** the record carries the boot_id (or the btime as a fallback), and a
  record from an earlier boot is ignored.
- **SIGHUP and SIGPIPE are ignored** process-wide, because releasing Android kills adbd
  and the shell the command may be running from.

### Several functions in one bind (`start`)

A host reads the device's interfaces once, when it enumerates, and configfs refuses to link a
function into a bound gadget (`config_usb_cfg_link()` returns `EINVAL` while `udc_name` is
set). So every function added later unbinds the whole device for a moment, and the host loses
every drive with it: a system it booted from one of them loses its root. `usb-arsenal start
storage tether hid` avoids that by binding once. Each function exports a `struct ua_part`
(`usbarsenal.h`) in three steps that its own `<function> start` also uses:
- **`prep`:** reads the setup and checks everything that can fail before the gadget is
  touched (images opened and prepared, NAT, a running daemon, the gateway's cable). It returns
  what is left: nothing when the function runs already, only `serve` for tethering that runs
  without its network side, else `stage` and `serve`.
- **`stage`:** runs between the one `begin` and `commit`, and takes out what it made if it
  fails; `unstage` takes out a function staged before a later one failed, so the commit binds
  the gadget as it was.
- **`serve`:** runs after the bind: the tether interface and its daemon, the HID nodes'
  access, the storage log, then `ua_running_take`. A tether serve that fails removes its
  function (one more replug), as `tether start` does.

### The gadget

USB Arsenal builds its own configfs gadget, `usb_arsenal`, next to Android's `g1`, and
never touches `g1` beyond unbinding and rebinding it. Stock Samsung 4.14/4.19 configfs
cannot create a second gadget (every gadget registers its uevent device as a hardcoded
`android0`, so the `mkdir` fails as ENOMEM, and symlinked functions stay in `linked_func`
until `android0/functions` is written). There USB Arsenal refuses and names patches `0001`
and `0002` in `kernel-patches/4.14/`, which fix both. The failed `mkdir` (ENOMEM, from
`device_create()` refusing a second `android0` before anything is set up) is the
detector: it changes nothing but a sysfs duplicate-name line in `dmesg`. Riding inside `g1` instead was tried
and removed: Android's HAL rewrites `g1` on every plug and mode change, and racing it
breaks ADB and MTP.

### No ADB in our gadget

ADB stays off while USB Arsenal holds the port, on purpose. adbd talks through a FunctionFS
instance, and the kernel unbinds whichever gadget that instance is in each time adbd closes `ep0`
while bound (`ffs_closed()` calls `unregister_gadget_item()`, in the 4.9 and 5.15 trees alike).
adbd closes it on every `FUNCTIONFS_DISABLE`, which the host causes with each USB reset or
disconnect, and whenever adbd restarts (AOSP `packages/modules/adb@1cf2f01`, `daemon/usb.cpp`).
Android lives with that because init or the gadget HAL rebinds `g1` when adbd sets
`sys.usb.ffs.ready=1` again. In our gadget every one of those rebinds would be a replug, and a PC
booting from a served drive resets the bus several times on the way up (firmware, bootloader,
kernel), so its drive would drop mid-boot. Sharing `g1` instead (NetHunter's way) has the same
replugs, only recovered by Android, plus the HAL race above. Putting it in ours would also need a
second FunctionFS name, since `g1` owns `adb` and names are global (`ffs_name_dev()` returns
EBUSY), mounted over `/dev/usb-ffs/adb`, which adbd hardcodes.

A gadget with no FunctionFS daemon has nothing that can unbind it: a host reset re-enumerates it,
and Android never writes to it. ADB over the tether link (adbd restarted with
`service.adb.tcp.port`, firewalled to the USB interface, since adbd cannot listen on one address)
would work without touching the gadget; it was looked at on 2026-12-12 and not built.

### Pullup: the Android HACK, and a trap

Android's UDC core comments out the pullup after bind on some kernels, so the host sees
nothing until userspace connects. `soft_connect` raises it, but **on 4.14 cores "connect"
calls `usb_gadget_udc_start()` unconditionally**. On an already started dwc3 that frees
the controller IRQ while in use, and the next unbind panics (seen on the S10).

`pullup()` therefore does nothing when the UDC state leaves "not attached" within 1 s,
and otherwise writes the balanced pair `disconnect`, then `connect`. Never write
`connect` alone.

### android0 and gadget removal: a third trap

Android's configfs (`CONFIG_USB_CONFIGFS_UEVENT`) gives every gadget an `androidN` device
in `/sys/class/android_usb`, all created with devt `MKDEV(0, 0)`. `android_device_destroy()`
removes the dropped gadget's attribute files, then calls
`device_destroy(class, gi->dev->devt)`, which looks the device up by devt and finds the
oldest: `android0`, owned by `g1`. So removing any second gadget destroys Android's device,
and `UsbDeviceManager`, which listens for `DEVPATH=.../android0`, goes deaf until a reboot.
ADB keeps working (FunctionFS), which hides it; the USB notification and USB tethering do
not. Found on the a166p after about 110 gadget drops (each command's create-and-remove
test of `usb_arsenal`, check's probe gadget, every `stop`) had left `android109` and
`android110`, both without attributes.

`keep_gadget()` is true whenever `/sys/class/android_usb` exists. Then `ua_gadget_open`
creates `usb_arsenal` once and keeps it, probes run inside it, and teardown unbinds it and
removes our functions and links but not the directories. `ua_gadget_in_use()` (bound, or
links in `c.1`) replaces "the directory exists" for `stop` and the crash-recovery rebind.
The patches in `kernel-patches/` (4.9 to 6.6) fix the kernel side with
`device_unregister()` on the gadget's own device.

### Samsung f_ncm: another trap

`CONFIG_USB_ANDROID_SAMSUNG_COMPOSITE` NCM keeps per-system state, and a second NCM
instance next to Android's `ncm.0` destroys `android0` and panics. `ua_ncm_unsafe()`
(`src/check.c`) is true when `android0/terminal_version` exists without
`android0/ncm_instances` (the marker patch `0003` adds). When it is true, no NCM
directory is created, not even to probe, and `tether` uses RNDIS.

Samsung's f_ncm also creates its netdev only at bind, and the `u_ether_configfs` stores
(`dev_addr`, `host_addr`, `qmult`) dereference it unchecked. So `tether` reads `dev_addr`
before writing the MACs, and skips them if the read fails. Patch `0003` gives the netdev
to the instance, as mainline does.

## Capability probing (`src/check.c`)

Each function is probed by creating `<type>.arsenal_probe` and removing it, in the
gadget we would use or in a throwaway one. The kernel loads `usb_f_<type>` on demand, so
modular builds count. The probe instance does not start with `ua`, so a probe left
behind by a crash is never linked. `ua_check_requirements` is the quick gate before each
action; `check` prints the full report.

## The workspace

`/data/local/USB-Arsenal` on Android, `/var/lib/USB-Arsenal` on Linux and in containers,
laid out like Droidspaces' (`Logs`, `Pids`, `Net`, plus `Gadget`, `bin`). There is no
daemon: every copy of the binary acts itself, as root. A container runs it directly and
shares Android's hand-back record by bind-mounting the Android workspace over its own
([containers.md](../containers.md)).
- `ua_ws_path()` creates directories only as root; a non-root caller only gets paths.
- The workspace must be root-owned and not group- or world-writable, or the command
  refuses before anything changes hands.

## Profiles (`src/config.c`)

One table of keys drives loading, validation, `generate` and `show`. The loader follows
Droidspaces' `config.c`:
- `key=value` lines and `#` comments;
- a bad value or an unknown key warns and keeps the default;
- writes are atomic (mkstemp, fsync, rename, then fsync the directory).

The active profile is `Gadget/identity.conf`, a symlink to the user's file. `build_skeleton()`
reads it on every take and rebind; the commands read their defaults from it.

## The setup (`src/setup.c`)

What each function starts with, in the same format and through the same table machinery
(`ua_table_load`, `ua_key_set`, `ua_write_atomic`, a second key table). Two files in `Gadget/`:
- **`setup.conf`**, the draft: `setup set` edits it, and a `start` with arguments merges them
  in first (Droidspaces' rule: the flags given to a start are saved, a later bare start needs
  none). `udc` stands in for `--udc`, read in `main()`.
- **`running.conf`**, what the last successful start of each function used: written by each
  `do_start` after `commit` (storage per LUN), a function's keys cleared by its `stop` and by
  `storage eject`, the file removed by `ua_gadget_teardown`. It carries the boot id, so after
  a reboot it reads as empty.

`<function> apply` brings what runs to the setup, deciding against the kernel: storage LUN by
LUN (eject, in-place swap under the lock, one commit for the rest, nothing for a LUN already
serving its file), HID, and tether when `ua_tether_apply_replugs` says so, by swapping the
function inside the caller's `begin`, one replug of the whole gadget that never hands the port
back to Android (`ua_crit_leave` closes that section when `do_start` committed). Tether replugs
for NCM against RNDIS, and for a lease the host holds going stale (a new address, DNS or
gateway while it is served), since a host asks again only when it sees the device again and a
short carrier blip does not make every DHCP client ask. Turning the network side on or off, or
a new upstream, only restarts the daemon on the same link (taken down while nothing is
served): `net_down` takes off the IPv4 address it added (`ds_nl_del_addr4`) and flushes IPv6
by turning it off and on, so the next start finds a clean link. A daemon that had to be
SIGKILLed cleaned nothing; rather than replug a host it was told keeps its drives, that apply
fails and names `tether stop`.
`status --json` prints `boot_id`, `setup`, `running`, `pending` (linked and the two differ,
empty values compared as the profile's) and `replug` (whether tether's apply replugs). The Android app is one client of this: it edits the
setup, starts bare, applies, and shows `pending`; it keeps no setup of its own
([research/06-app-state.md](research/06-app-state.md)).

## The tether process (`src/gadgets/tether/`)

`tether start` forks the network side and waits on a pipe for it to report up or down.
Its main loop is Droidspaces' route monitor with our own subnets and interface: it
listens for rtnetlink rule, route, link and address events (a netd default-network swap
is a rule event), lets a burst settle for 200 ms, then reprobes. A 1.5 s heartbeat
reprobes too, for kernels with broken notifications. Each reprobe:
- notices a re-created netdev (a new ifindex, M62 frees it on unbind), and brings it
  up, re-adds the addresses and restarts DHCP;
- re-adds the Android policy rules and, when `ds_ipt_host_rules_present()` says one is
  missing, the firewall rules (netd flushes both when it restarts);
- follows the uplink, moving the IPv4 and IPv6 FROM rules. Automatic mode keeps a rule
  through a transient loss; a pinned `--upstream` that disappears loses it.

Forwarding is re-asserted on every pass, on Linux as on Android, and never turned back
off: a Droidspaces container or Android's own tethering may be routing through it. The
two monitors coexist because every rule either one touches carries its own subnet or
interface; only the MSS clamp is shared, and nobody removes it.

In gateway mode the reprobe instead keeps `usb0` on the `ua-usb` bridge and the veth plugged into
the container's current namespace. The veth is created with its far end born there,
under its final name, and rebuilt when the container's namespace inode changes.
