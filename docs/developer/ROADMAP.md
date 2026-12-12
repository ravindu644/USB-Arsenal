# Roadmap: USB Arsenal

**Goal.** One static binary that turns a phone (or any Linux board with a USB device
controller) into a composite USB gadget: a drive that boots an ISO, USB tethering, and a
keyboard and mouse at `/dev/hidgN`, all at once, and that always hands the controller
back to its owner afterwards.

**Background.** [research/01-kernel-survey.md](research/01-kernel-survey.md) has the
per-kernel facts every decision below rests on.
[research/02-android-usb-handoff.md](research/02-android-usb-handoff.md) covers taking
the controller from Android and giving it back.

**Decisions.**
- Runs on any Linux, not only Android. Android-only steps (`setprop`, `g1`, `android0`)
  sit behind `is_android()`.
- Capabilities are probed at runtime by doing the real thing (create a function, remove
  it). `check` reports them, and every command fails closed on what it needs.
- Configfs is the floor. Kernels without it (stock 3.18) are refused with a reason; the
  legacy `android_usb` gadget is out of scope.
- One backend: our own gadget next to Android's `g1`. Stock Samsung 4.x kernels, which
  cannot create a second gadget, are refused and pointed at `kernel-patches/4.14/`.
- One UDC is used automatically. With more than one, `--udc` is required.
- git-style CLI: `usb-arsenal <command> <action> [options]`, each command with a full
  `--help`. See [usage.md](../usage.md).
- Networking comes from Droidspaces (`src/net/`), same author, GPL-3.0-or-later.

Tick a box only when the item is merged and verified as described in its phase.

## Phase 0. Gadget core, `check`, CLI
- [x] Makefile modelled on Droidspaces: `native`, `aarch64`, `armhf`, `x86_64`, `x86`,
      `format`, `clean`; bare `make` prints help
- [x] `src/include/usbarsenal.h` as the single header; logging via `ua_log`/`ua_warn`/
      `ua_error`/`ua_debug`
- [x] configfs discovery (`/sys/kernel/config` or `/config`, mounts configfs and loads
      `libcomposite` when needed)
- [x] UDC selection from `/sys/class/udc`, `--udc` required when ambiguous
- [x] Handoff state file written (and fsynced) before the controller changes hands;
      ignored after a reboot (boot_id)
- [x] Own-gadget backend: release Android (`sys.usb.config none`), build, bind,
      `soft_connect`, wait for `configured`
- [x] Teardown restores the previous owner; every failure after `begin` routes through it
- [x] Stop signals held during the handoff; SIGHUP/SIGPIPE ignored so a dying adb shell
      cannot interrupt it
- [x] `check`, `status`, `stop` (idempotent, doubles as crash recovery)
- [x] `check --json` and `status --json` for the Android app; `Net/tether.info` holds
      `key=value` lines both outputs read
- [x] `tests/dummy_hcd.sh`: end-to-end on a Linux PC through dummy_hcd. All 9 checks
      pass on Fedora (kernel 7.2, mainline configfs)
- [x] Android detected from the kernel (`g1` + `/sys/class/android_usb`), not `/system`,
      so it works from inside a container; `g1` rebound by hand where `setprop` is absent
- [x] Gate on hardware: `stop` gives ADB back; `kill -9` mid-bind, then `stop`,
      recovers. a166p (5.15): `g1` rebound, `kill -9` recovered, `adb devices` saw the
      phone again. S10 (M62 4.14): `stop` after an NCM tether gave back
      `mtp,conn_gadget,adb` and ADB returned
- [x] `start FUNCTION...`: every function named, from its setup, in one bind (each split into
      prep, stage and serve); `tests/dummy_hcd.sh` checks one enumeration and nothing linked
      on a setup that cannot start (passes on Fedora, kernel 7.3)
- [x] Hardware: `start storage tether hid` on the a166p: one enumeration on the host (a Fedora
      PC: devnum 5 to 6, the drive, NCM and HID together), `stop` gives `mtp,adb` back. From the
      app: three picks, one Start, one Replugging, Bound
- [ ] Hardware: a PC booted from the drive stays up through `start` and a tether apply

## Phase 1. `storage`
- [x] `start IMAGE` with `--mode auto|cdrom|disk|rw` and `--lun N`
- [x] auto mode: MBR (`0x55AA` at 510) or GPT (`EFI PART` at 512) boots as a read-only
      disk, anything else as a CD-ROM
- [x] Attribute order: `removable`, `cdrom`, `ro`, then `file`
- [x] Hot-swap: `start` on a live LUN changes the medium without a rebind
- [x] Extra LUNs on a live function (unlinked while `lun.N` is created; EBUSY otherwise);
      a failed `start` only undoes what it made
- [x] `eject` via `forced_eject` (6.6+) or an empty `file`
- [x] Warning above the 2.36 GB CD-ROM clamp, refusal below the 300-frame minimum
- [x] SELinux: relabel images the kernel domain may not read (tmpfs, unlabeled) to
      `media_rw_data_file`
- [x] Mode change or host medium lock falls back to a rebind (clears the lock)
- [x] Hardware (a166p to a Fedora host): FAT image read as a disk (label seen), ISO read
      as `sr0` iso9660, swaps work
- [x] Hardware: a hybrid Linux ISO actually boots a PC as a disk (S10, Alpine 3.23
      x86_64, UEFI on an MSI laptop, to the login prompt)
- [x] Hardware: the same ISO boots from `sr0` in `--mode cdrom` (El Torito, UEFI)
- [x] Hardware: a non-hybrid ISO (Windows) boots from `sr0`; legacy BIOS boot (with
      `0004` to `0006`, see Phase 1 below and the status log)
- [x] Hardware: swap while live, host sees a medium change, no re-enumeration (a166p,
      after unmounting on the host)
- [x] Port PiKVM's DVD-ROM emulation to `kernel-patches/4.14/0006`, on top of the
      upstream READ TOC fixes as `0004` and `0005` (see research/03)
- [x] Hardware: a CD-ROM image over 2.36 GB boots into Windows with `0004` to `0006`
      (S10, 4.9 GB WinPE 11 ISO, `--mode cdrom`, MSI UEFI, UDF mounted)
- [x] Hardware: a 4.9 GB Windows PE ISO boots and mounts its UDF volume from a 2048-byte
      loop device in disk mode, stock kernel (S10, MSI, UEFI)
- [x] `storage --mode dvd`: big plain ISOs through a 2048-byte autoclear loop device,
      picked by auto mode past the CD-ROM limit; SELinux checked first (fail closed);
      the module ships the `loop_device` rule as `sepolicy.rule`. Verified on the S10:
      auto picks dvd, status names the ISO, loops cleaned up after a swap and `stop`
- [x] Hardware: the module's `sepolicy.rule` loaded at boot (S10, no manual patch)
- [x] Hardware: legacy BIOS. `cdrom` with `0004` to `0006` boots the 4.9 GB WinPE ISO on
      a 2012 Samsung NP300E in legacy and in UEFI mode. `dvd` is not even listed there,
      in either mode: it needs newer UEFI (works on the MSI)
- [x] The fail-closed SELinux path on a device without the rule (marked done without a
      device that lacks it; the check reads selinuxfs `access`, see research/03)

## Phase 2. `hid`
- [x] Boot keyboard (8-byte report) and mouse (5 buttons, X, Y, wheel, pan; 5 bytes)
- [x] Node found by the function's `dev` major:minor, not by name
- [x] `--perm` (default 0660) and `--group` (default root), saved and re-applied after
      every rebind (the kernel recreates the nodes as 0600 root)
- [x] Hardware (a166p to Fedora): the host registers a keyboard and a mouse; reports
      written to `/dev/hidg1`/`hidg2` are collected by the host
- [x] Hardware: a keypress report types on the host, the mouse moves (a166p to Fedora,
      written from a container through the kernel's devtmpfs)
- [x] `--interval N` sets the keyboard's HID poll interval (needs the f_hid patch). Measured
      on the a166p 5.15 with the patch, typing 816 characters over `--hid`: interval 4 (1 ms,
      the stock default) 884 chars/s, 3 (500 us) 2377, 2 (250 us) 6640, 1 (125 us) 11207, all
      at 100% accuracy. 12.7x from 4 to 1, and the MT6835 beats one report per microframe
- [x] No process holds our `/dev/hidgN` across an unbind: f_hid frees or resets its wait
      queue under a sleeper and the kernel BUGs ([research/07](research/07-f_hid-open-node.md)).
      Every unbind kills the holders; verified on the M62 (4.14) with the probe that panicked it
- [ ] The f_hid lifetime and rebind patches built and the probe run on a patched kernel
- [x] A horizontal wheel (AC Pan) as the mouse report's fifth byte, for the app's two-finger scroll

- [ ] Quacky: a headless Arch install, shipped as `archinstall.qk`. Storage serves the Arch
      ISO, which boots to a root shell and leases from the tether; the script waits for that
      lease, not a fixed delay, since typing into a shell that is not up yet is the real
      risk. The `archinstall` config can be typed (no dropped characters at 75K WPM) or come
      over the tether or a second LUN
- [ ] Hardware: the HID keyboard in firmware (boot menu, BIOS setup) on the MSI and the
      NP300E. Until then the Arch flow needs USB first in the boot order

## Phase 3. `tether`
- [x] NCM first, RNDIS fallback (`--rndis`, or automatic when NCM is missing)
- [x] RNDIS Microsoft OS descriptors (own backend)
- [x] Stable MACs derived from `ro.serialno` / `/etc/machine-id`
- [x] Daemon: address, DHCP (Droidspaces `dhcp.c`), NAT (`iptables.c`), uplink detection
      (`uplink.c` from `network.c`), Android policy rules
- [x] Re-asserts `ip_forward` and follows the uplink between Wi-Fi and mobile data
- [x] Droidspaces' route monitor ported with our own constants: rtnetlink events plus a
      1.5 s heartbeat, policy and firewall rules reinstalled after a netd flush,
      forwarding re-asserted on Linux too and never turned back off, a vanished pinned
      uplink drops its rule. Hardware (S10, next to a running Droidspaces): deleted
      MASQUERADE, FROM rule, IPv6 TO rule and `ip_forward` all back within one
      heartbeat with no ping lost on the host; Wi-Fi off and on followed, IPv4 back ~4 s
      after Wi-Fi reconnected; Droidspaces' own rules untouched
- [x] Hardware: a handoff between mobile data and Wi-Fi (a166p, `rmnet0` to `wlan0`: the
      FROM rule followed within one 2 s sample of wlan0 getting its address, and the
      host's pings started the next second). Wi-Fi to mobile is the same code path in
      reverse; the S10 earlier refused its IPv6-only IMS bearer `rmnet1`, as it should
- [x] `--no-net` for a bare network function
- [x] Refuses clearly when the interface is in another network namespace (container),
      and a failed start removes the function it added
- [x] Hardware: host gets a lease and is online (a166p, S10)
- [x] Hardware: after `stop`, Android's own USB tethering still works (a166p, once
      `android0` is no longer destroyed; see the 2026-10-19 log)
- [x] Re-apply the address and restart DHCP when a composition change re-registers the
      netdev (M62: verified, host re-leased after a storage re-plug)
- [x] Container support: superseded by the daemon (Phase 5), which runs in the host
      namespace and serves containers over a socket; see
      [research/05-netns.md](research/05-netns.md) for the options weighed
- [x] IPv6 NAT mode, ported from Droidspaces' NAT66: ULA `fd75:7361::/64` on the link
      (`fe80::1` plus `::1`), RAs from the DHCP thread, ip6tables MASQUERADE, policy
      rules on Android following the uplink's IPv6 table, an IPv6-only uplink accepted
      when nothing carries IPv4. Fails closed to IPv4 only without the nat table.
      Hardware (S10): host took a SLAAC address, pinged `2606:4700:4700::1111` through
      the link, and `ifconfig.co` saw the phone's Wi-Fi IPv6; `stop` removed every rule
- [x] IPv6 in gateway mode: the Android side keeps IPv6 off on `usb0`, the bridge and
      the veth; OpenWrt's odhcpd (VirtualAP's `vaplan` settings) serves the host. Verified
      on the a166p with `--gateway-iface vaplan0`
- [x] `tether apply` restarts the network side on the same link when the host holds nothing
      stale (DHCP and NAT on or off, upstream, the gateway's cable name), and replugs for
      NCM against RNDIS or a new address, DNS or gateway while served; `net_down` takes off
      only the address it added; a function the kernel lacks is refused before anything goes.
      `tests/dummy_hcd.sh` counts the replugs by devnum (passes on Fedora, kernel 7.3, which
      has no RNDIS, so the refusal path ran)
- [x] Hardware (a166p): DHCP and NAT on and off by `tether apply`, from the command line and the
      app's Not applied sheet, with the host's devnum and drive unchanged; the link down while
      nothing is served

## Phase 5. Daemon, containers, gateway (see [containers.md](../containers.md))
- [x] Workspace `/data/local/USB-Arsenal` / `/var/lib/USB-Arsenal`, laid out like
      Droidspaces' (`Logs`, `Pids`, `Net`, `Gadget`, `Run`, `usb-arsenald.pid`)
- [x] `usb-arsenal daemon [--foreground] [--gid N]`, `daemon stop`: Droidspaces' daemon
      ported to a filesystem socket (`Run/usb-arsenal.sock`, `0660 root:3460`)
- [x] Access: root or the `usb-arsenal` group (`SO_PEERCRED`, `SO_PEERGROUPS`, `/proc`
      Groups), fail closed
- [x] Client relay for every command; `storage start` passes the image as an fd
      (`/proc/self/fd/N` to the kernel, no path translation)
- [x] `tether start --gateway NAME|--gateway-pid|--gateway-netns [--gateway-iface]`:
      `usb0` on bridge `ua-usb`, veth born inside the container, re-plugged after a
      container restart or a gadget rebind
- [x] KernelSU/Magisk module (`make module`): picks the ABI binary, starts the daemon at
      boot
- [x] Hardware (a166p): daemon, relayed storage with fd passing, relayed NAT tether
      (host online via `wlan0`), gateway into OpenWrt (host leased and online via
      OpenWrt), gateway surviving a gadget rebind
- [x] Hardware: client inside a Droidspaces container through the bind-mounted `Run/`:
      root (storage from a container path, HID, NAT tether: host online through the
      phone), group member (status, storage of their own image), non-member refused
- [x] Hardware: gateway re-plug after an OpenWrt container restart (new pid and netns;
      cable re-plugged automatically; host's DNS through OpenWrt back after ~13 s, then
      one ~7 s blip while OpenWrt's services start)
- [x] Hardware: module flashed, daemon up after boot (S10)

## Phase 6. Identity profiles (see [identity.md](../identity.md))
- [x] `identity generate FILE [--force]`: every key, with defaults and comments
      (Droidspaces config.c style loader and atomic writes)
- [x] `identity set FILE`: symlink in `Gadget/identity.conf`, or a copy when the daemon
      cannot see the file; re-plugs a live gadget
- [x] `identity show`, `identity unset`; a vanished profile is reported and the
      defaults used
- [x] Profile drives descriptor IDs, strings, serial (default from `ro.serialno`),
      MaxPower, SCSI inquiry, tether MACs, and the defaults of storage, tether and HID
- [x] Hardware: container profile copied, host saw `18d1:4ee8` Google/Pixel/TEST123 and
      the inquiry string, leased from the profile's subnet; live change re-plugged once;
      Android-side profile symlinked, deletion reported

## Phase 7. Android app (see [app.md](../app.md))
- [x] Kotlin and Compose foundation in `Android/`, no Material: the LCD language of
      `DESIGN.md` (tokens, sprites, stepped motion, haptic tiers, focus cursor)
- [x] Root: a short-lived shell per operation with a timeout, one ordered lane for gadget
      changes, reads beside it; `status --json` and `check --json` parsed
- [x] Setup: Welcome, Root, Controller (several UDCs), Check, Backend (the ported
      Droidspaces installer, binary then module)
- [x] Screens: Home with Pin acting out the port, Storage, Tether, HID, Keys + mouse,
      Identity, Log, Settings
- [x] Font scale 1.3, reduced motion, keyboard, D-pad and gamepad, TalkBack
- [x] Ship: adaptive icon and splash, signed and R8-shrunk release, the APK in CI with a
      versionCode per commit
- [ ] Window size classes: list-detail at 600dp and up
- [ ] Screenshot parity with `docs/developer/design/rendered/`
- [ ] Quacky screen under HID (a WIP page today): layout variants on a Design canvas in
      the LCD language first, then the build. An editor to type a script in, a dropdown that
      loads `.qk` files, Dry run and Run
- [x] Hardware: HID, Identity and Storage from the app on the a166p; setup, haptics and a
      tether started from Home's switch (the PC leased `192.168.42.130`) on the S10

## Phase 4. UVC (TODO)
- [ ] `f_uvc` plus a userspace frame feeder, after the kernel's `uvc-gadget` sample

## Stretch
- [x] `check --json` for a future app frontend (Droidspaces' encoder; Droidspaces itself
      renamed `--format` to `--json` to match)

## Verification on hardware
- [x] Exynos9820 on M62-backport (S10, own gadget, pullup HACK): storage, HID, RNDIS
      and NCM tether (with `kernel-patches/4.14/`), IPv6, re-plug follow, ADB back after
      `stop`; see the status log for the panics fixed on the way
- [x] Samsung 5.15 (a166p, own gadget): every command, containers, gateway mode

## Status log
- 2026-10-18: Research done (kernel survey, Droidspaces conventions, prior art).
  Phases 0 to 3 implemented and building clean with `-Werror` for x86_64, aarch64 and
  armhf. Nothing has run on hardware or under dummy_hcd yet.
- 2026-10-18: First hardware run, a166p (MT6835, 5.15.178) from inside the Droidspaces
  Ubuntu container over SSH, no USB host attached. `check` all green (own gadget, every
  function, NAT). Verified: handoff from `g1` and back, `kill -9` recovery, storage
  auto disk/CD-ROM and hot-swap, HID nodes (`/dev/hidg1`/`hidg2`, Android's `hid.gs0`
  holds `hidg0`), NCM, composition changes keeping state, `stop` idempotent. Found and
  fixed: Android detection failing in a container, EBUSY on adding a LUN to a linked
  function, failure paths deleting live LUNs, extra LUN dirs blocking teardown, failed
  tether start leaving its function. Not verifiable from the container: enumeration on
  a host, tether network side (`usb0` lives in Android's netns).
- 2026-10-18: Phone on the Fedora PC's USB. Storage: the host saw the disk but every
  read failed; root cause was SELinux (the kernel's file-storage thread may not read
  tmpfs or unlabeled files). Fixed with an automatic relabel, after which the host read
  the FAT16 image and the ISO as `sr0`. Found that a mode switch or a host medium lock
  makes a live swap fail with EBUSY on 5.15, so those cases now rebind. HID: the host
  registered a keyboard and a mouse, and reports were delivered. `stop` gave back MTP
  and ADB (`adb devices` lists the phone). Netns research done
  (research/05-netns.md).
- 2026-10-18: Code review by three parallel read-only agents (core, gadget commands,
  lifted net code and build). Fixed:
  - The handoff file was dropped even when giving the controller back failed. It is
    now kept until Android's gadget is bound again.
  - Hand-binding `g1` could race init. It now waits up to 10 s for Android's mode, and
    only binds `g1` once its functions are linked.
  - Added a state lock over every handoff.
  - `commit` reported success after link failures.
  - Saved and restored `android0/enable` on piggyback.
  - Probe names no longer look like ours.
  - readdir-while-rmdir.
  - The state directory is refused if unsafe (symlink or foreign owner).
  - A boot marker fallback when boot_id is hidden.
  - `stop` is a true no-op when nothing is held.
  - A missing tether daemon pid after a binary update.
  - `hid start` destroying an existing keyboard or mouse.
  - HID permissions lost on rebind.
  - No pid file for foreground tether.
  - Teardown now stops the tether daemon.
  - iptables `-i ""` on an empty interface.
  - Option error messages.

  Regression on the a166p with the Fedora host attached: CD-ROM plus writable disk plus
  HID together; the host wrote a file through the writable LUN and it landed in the
  phone's image; `stop` gave ADB back.
- 2026-10-18: Daemon and client (filesystem socket, root or group 3460), workspace moved
  to `/data/local/USB-Arsenal`, KernelSU module, gateway tether mode. Verified from the
  Android side against the Fedora host: relayed storage via fd passing, relayed NAT
  tether (host online through `wlan0`), gateway into the OpenWrt container through its
  existing VirtualAP `vaplan` interface (host leased and online through OpenWrt), and
  the gateway surviving a gadget rebind.
- 2026-10-18: Container client verified on the a166p. `Run/` is bind-mounted into the
  Ubuntu container. As root: `check`, `storage start /var/tmp/fat.img` (fd passing from
  the container's rootfs; host read FAT16), `hid start`, and `tether start`, which now
  works from inside the container because the network side runs in the daemon (host
  default route through the phone, `ping google.com` fine). As a member of group 3460:
  `status` and `storage start --lun 1 ~/user.img` (opened with the user's own rights).
  A non-member gets "Permission denied" and exit 1, and `version` now says
  "daemon, but no access". `stop` as the group member gave back ADB.
  Host-side note: with storage or HID in the gadget, the host names the NCM interface
  `...i3`, and NetworkManager may need `nmcli device connect` the first time.
- 2026-10-18: OpenWrt restart under gateway mode. `droidspaces --name=OpenWrt restart`
  changed the pid (27088 → 20373) and the netns. The tether loop logged "not running",
  then re-plugged `vaplan0` into the new namespace, where netifd brought it back as
  192.168.42.1. Host side: DNS through OpenWrt down about 13 s (Droidspaces' graceful
  stop plus boot), then one ~7 s blip during OpenWrt service start-up, then stable. The
  host kept its lease; nothing was needed on the PC. Lesson: the test host must not
  route its default traffic over the USB link, or a gateway restart stalls the test
  machine itself (a NetworkManager profile with `never-default` did it).
- 2026-10-18: All functions at once from the Ubuntu container (writable disk, HID
  keyboard and mouse, NCM tether through the daemon), checked on the host. A cable
  unplug and replug brought the whole composite device back on the host by itself:
  the UDC's VBUS handling raises the pullup again on the own-gadget backend.
- 2026-10-18: Identity profiles. Verified from the container (copy) and from the
  Android shell (symlink). The host saw the profile's VID/PID, strings, serial and SCSI
  inquiry string, and leased from the profile's tether subnet. A live `set` re-plugged
  once. A deleted target was reported, and the defaults applied.
- 2026-10-18: S10 on the M62 kernel (4.14). Two kernel panics, both fixed and
  documented in research/01:
  1. Our unconditional `soft_connect` "connect" double-started dwc3, which freed its IRQ
     while in use, and the next unbind panicked. `pullup()` now only acts when nothing
     enumerates, and then as a balanced disconnect + connect.
  2. Samsung's f_ncm destroys `android0` when a second NCM instance cannot add
     `terminal_version`, and our capability probe was that second instance. NCM
     directories are now never created when `android0/terminal_version` exists;
     `tether` uses RNDIS there.

  Then verified on the S10: storage plus HID (host saw the disk and both devices),
  RNDIS tether (host leased 192.168.42.130), and the tether daemon following the netdev
  M62 re-creates on every re-plug (host re-leased, disk alongside). `stop` gave back
  MTP. The kernel log stayed clean.
- 2026-10-19: Docs rewrite. A README under 150 lines; user pages in `docs/`
  (installation, usage, tethering, containers, identity, kernel requirements,
  troubleshooting); developer material in `docs/developer/` (architecture, testing,
  research, references, this roadmap). INIT.md and the duct-tapes notes are retired; the
  Samsung piggyback notes live on in architecture.md. Kernel fixes are exported to
  `kernel-patches/4.14/` (0001-0003, verified to apply in order to M62-backport) and
  wired into kernel-requirements.md. `check` no longer lists UVC.
- 2026-10-19: S10 NCM, the rest of the way. With the android0 fix in place, `check`
  showed NCM as safe, and two more Samsung f_ncm panics followed:
  - `tether start` crashed in `ncm_opts_dev_addr_store`: the netdev existed only after
    bind. `tether` now reads `dev_addr` before writing MACs, and the kernel fix gives the
    netdev to the instance (mainline/5.15 lifecycle).
  - At link-up the rx worker crashed unlinking a freed skb: `ncm_unwrap_ntb()` queued the
    original skb as the last datagram and then freed it. A first reading blamed an
    unlocked `port_usb` read and produced a wrong patch, withdrawn before it was built.
    Decoding the oops' code bytes found the real fault (lesson in testing.md). The kernel
    fix copies each datagram, as mainline does.

  All three f_ncm fixes are squashed into one M62 commit and shipped as
  `kernel-patches/4.14/0003`. Verified on the S10 (kernel #3): NCM tether up, host
  offered .130, `ncm_instances` 2 while tethering and 1 after `stop`, `ncm0` kept its
  ifindex across a storage re-plug, a clean kernel log, MTP back.
- 2026-10-19: IPv6 tethering. NAT mode ported from Droidspaces' NAT66 under its own ULA
  (`fd75:7361::/64`, apart from Droidspaces' `fd64:7370::/48` so both can run); the
  uplink finder takes an IPv6-only uplink when nothing carries IPv4; `check` shows
  "IPv6 NAT". Gateway mode needed no code (IPv6 was already off on the Android side);
  tethering.md gains VirtualAP's odhcpd settings. Verified on the S10 next to a running
  Droidspaces NAT66: SLAAC, ping and HTTPS over IPv6 from the host, rules gone after
  `stop`, ADB back. Roadmap cleaned up: the hand-back gate, tethering on hardware,
  container support and the 5.15 line were done but still open.
- 2026-10-19: Route monitor. `tether`'s 2 s poll became Droidspaces' route monitor with
  our own subnets and interface (events over rtnetlink, a 1.5 s heartbeat, netd-flush
  repair). Forwarding is no longer restored on stop, which on Linux could cut a
  Droidspaces container off; Droidspaces' monitor now runs on Linux too, for the
  forwarding and the netfilter reconcile. Verified on the S10 (see Phase 3).
- 2026-10-19: First real boot. The S10 served alpine-standard-3.23.0-x86_64.iso in auto
  mode (read-only disk, MBR found); an MSI laptop's UEFI boot menu listed "UEFI: Linux
  File-Stor Gadget0414, Partition 1" and Alpine booted to `localhost login:`. The same
  ISO in `--mode cdrom` (host saw `sr0`, "File-CD Gadget") booted too. ADB came back
  after `stop` both times. Legacy BIOS and a non-hybrid ISO are still untested.
- 2026-10-19: Researched the 2.36 GB CD-ROM clamp. It comes from MSF addressing in READ
  TOC, is in every kernel up to the 6.6 GKI, and upstream NAKed removing it in 2015.
  PiKVM ships a DVD-ROM emulation patch (November 2025) that lifts it properly; EDK2's
  El Torito parser on a 512 or 2048-byte disk may avoid it with no patch. Both recorded
  in research/03 and as open items.
- 2026-10-19: Booted a 4.9 GB Windows ISO (Sergei Strelec WinPE 11) from the S10 on its
  stock f_mass_storage. In plain disk mode WinPE booted but could not mount its UDF
  volume (512-byte sectors put UDF's anchor in the wrong place). Behind a loop device
  with 2048-byte blocks, served in disk mode, it booted and mounted everything. Needs
  one SELinux rule so the kernel may read `loop_device`. Details in research/03.
- 2026-10-19: `storage --mode dvd` built in. Auto mode now serves a plain ISO over 2.36 GB
  from a read-only loop device with 2048-byte blocks and autoclear, so the loop goes when
  the LUN lets go of it. Checked on the S10 with the 4.9 GB WinPE ISO: auto chose dvd,
  Fedora read UDF with 2048-byte sectors, a swap and `stop` left no loop behind, ADB came
  back.
- 2026-10-19: The built-in `dvd` mode booted the MSI into WinPE with its UDF volume
  mounted (auto mode, no options), end to end through `storage start` and `stop`.
- 2026-10-19: The 4.14 DVD patch on the S10: Fedora read the whole 4.9 GB `sr0`
  (`scsi3-mmc drive`), but WinPE booted without its UDF volume. 4.14's READ TOC lacks
  format 1, which Windows needs. Rebuilt the M62 stack as the two upstream READ TOC fixes
  (`0004`, `0005`) plus PiKVM's patch as is (`0006`); the old single patch is on M62's
  `backup/dvd-v1`.
- 2026-10-19: With `0004` to `0006` on the S10, the 4.9 GB WinPE ISO in `--mode cdrom`
  booted the MSI and Windows mounted its UDF volume from the DVD-ROM. The host's
  multi-session query (READ TOC format 1) now answers. Both routes past 2.36 GB work:
  `dvd` mode on stock kernels, `cdrom` mode on a patched one.
- 2026-10-19: Flashed the module on the S10. After a reboot the daemon was running from
  the module, its `sepolicy.rule` was loaded (kernel may read `loop_device`), and
  `usb-arsenal storage start` from `/system/bin`, relayed to the daemon, served the WinPE
  ISO in `dvd` mode; `stop` handed the port back and the loop went with it.
- 2026-10-19: A 2012 Samsung NP300E. The 4.9 GB WinPE ISO in `--mode cdrom` (S10 with
  `0004` to `0006`) booted in UEFI mode to Windows Boot Manager and in legacy mode
  ("USB CD:: Linux File-CD Gadget") to Strelec's BIOS menu. `--mode dvd` did not appear
  in its boot menu in either mode, so `dvd` is for newer UEFI firmware and the patched
  `cdrom` is the one for older PCs.
- 2026-10-19: HID types. From the a166p's Droidspaces Ubuntu container (over SSH,
  `hid start` relayed to the daemon), boot keyboard reports written to `/dev/hidg1`
  typed "hello from usb arsenal" into Sublime Text on Fedora, and mouse reports on
  `/dev/hidg2` drew a square. The container saw the nodes because it mounts the kernel's
  devtmpfs, where the kernel creates them itself. `stop` from the container brought ADB
  back.
- 2026-10-19: Hot swap. From the a166p's container, `storage start --mode disk` swapped
  SWAP_A for SWAP_B on a live LUN (Fedora had unmounted it): "LUN 0 now holds", the same
  USB device number before and after, and the host kernel logged only a partition
  re-read, no disconnect. Images in the container's rootfs were relabelled from
  `unlabeled` and read fine.
- 2026-10-19: The a166p's USB tethering was greyed out and Android showed no USB
  notification. `android0` had been destroyed: `android_device_destroy()` finds its device
  by devt, all `androidN` share devt 0, so every gadget we removed (about 110 since boot)
  destroyed the oldest, starting with `g1`'s. Now our gadget is kept, unbound and empty,
  wherever `/sys/class/android_usb` exists, and probes run inside it. After a reboot:
  `check`, `hid start`, `storage start` (re-plug) and `stop` left `android0` alive, Android
  heard CONNECTED and CONFIGURED after the hand-back, and a second `stop` said "Nothing to
  stop".
- 2026-10-19: Android's own USB tethering after USB Arsenal, on the a166p with the
  keep-gadget fix: the USB notification was back, Settings enabled USB tethering
  (`rndis,adb`), Fedora got 10.39.186.64/24 by DHCP, pinged the phone, and resolved names
  through its DNS. ADB stayed up.
- 2026-10-19: Uplink handoff on the a166p. `tether` started on mobile data (FROM rule
  `lookup rmnet0`; no quota, so the host's pings failed). Wi-Fi on: at 15:59:53 the rule
  was `lookup wlan0`, and Fedora's once-a-second ping of 1.1.1.1 through the USB link
  went from failing to answering at 15:59:54, then answered every time until `stop`.
  `stop` handed the port back to Android's own tethering (`rndis,adb`), `android0` intact.
- 2026-10-19: IPv6 in gateway mode on the a166p. `tether start --gateway OpenWrt
  --gateway-iface vaplan0` reused VirtualAP's `vaplan` config (ip6assign 64, ra and
  dhcpv6 server, ra_default) with no OpenWrt changes. Fedora got
  fd13:d8d1:f9e7:1::/64 by SLAAC and a default route from OpenWrt's RA, pinged OpenWrt
  and 2606:4700:4700::1111, and ifconfig.co over IPv6 showed the public address of the
  phone's Wi-Fi (OpenWrt's NAT66, then Droidspaces'). Android side: `usb0`, `ua-usb` and
  `ua-gw` all had disable_ipv6=1 and no address. `stop` removed both and handed back.
- 2026-10-19: Removed the piggyback backend (riding inside Android's `g1` on stock
  Samsung 4.x). It was never verified on hardware, it rewrote `android0/functions`,
  `enable` and `g1`'s class, and Android's HAL rewrites `g1` on every plug and mode
  change, so users would have met races that break ADB and MTP. A missing feature beats a
  broken one: stock Samsung 4.x is now refused with the reason and `kernel-patches/4.14/`
  `0001` and `0002`.
  Stock Samsung is detected by the `mkdir` itself: it fails as ENOMEM in
  `device_create()` for a second `android0`, before anything is set up, so nothing
  changes.
- 2026-10-19: First run of `tests/dummy_hcd.sh`, on Fedora (7.2, mainline configfs). It
  found that every re-plug failed there: the gadget was unbound by writing "none" to
  `UDC`, which only Android's configfs accepts (mainline reads it as a controller name and
  answers EBUSY). Now an empty write, which unbinds on mainline, Android and Samsung's
  4.14 alike. With that and a stale image name fixed in the test, all 9 checks pass:
  disk, switch to CD-ROM, same-mode swap, HID next to storage, NCM, status, hid stop,
  and an idempotent stop that leaves nothing behind.
- 2026-10-19: Kernel patches for every tree from 4.9 to 6.6 (listed in
  kernel-requirements.md), each made on its tree and exported per version: the android0 destroy fix for 4.9,
  5.10, 5.15 and 6.6 (Pixel's `android_configfs_uevent.c`, which also cleared
  `android_opts` for any gadget and unregistered under a spinlock); the f_ncm
  instance-count fix ported to 4.9, where the per-instance `f_ncm` setup device was a
  second way to crash; the upstream READ TOC fixes replacing Samsung's `_SUPPORT_MAC_`
  raw TOC on the A01; PiKVM's DVD patch everywhere, with Samsung's short mode page 0x2A
  kept as the disk-LUN fallback on sm8550 and 4.9 so a CD-ROM does not report it twice.
  The 4.14 bring-up patch now guards its `linked_func` uses with
  `CONFIG_USB_OLD_CONFIGFS`; it did not build without that option. Every touched object
  compiles on its own tree; nothing but the S10's 4.14 has been booted. Three exported
  patches carried an AI co-author trailer from their M62 commits; removed.
- 2026-10-19: CI and versioning, ported from Droidspaces. `.github/workflows/ci.yml`
  builds the module on every push (Droidspaces' musl toolchain release, no riscv64),
  uploads `usb-arsenal-v<ver>-<hash>.zip`, and on a manual run with `create_release`
  tags and publishes a release with a git-log changelog; Telegram is optional, as there.
  `make bump NEW=x.y.z` sets `UA_VERSION` and module.prop; `make module` now writes
  `versionCode` (major*1000 + minor*100 + patch*10, 100 for 0.1.0). Not run on GitHub yet.
- 2026-10-19: On the a166p (v1.0.0): `check --json` through the daemon printed valid
  JSON, byte for byte the same as a direct run, with every probe 1 and exit 0. Inside the
  OpenWrt container, with no daemon socket, `version` said `mode: direct` and `hid start`
  printed the warning about the container's own hand-back record, then served
  `/dev/hidg1` and `/dev/hidg2`; `stop` from the container handed the port back to
  Android's own tethering (`rndis,adb`) with `android0` intact.
- 2026-10-19: CI releases on a tag push: one job builds
  on every push and PR, and a `v*` tag (or a manual run with `tag_name`) also publishes
  the zip and `SHA256SUMS` with generated release notes. A tag that does not match
  `UA_VERSION` fails the build.
- 2026-10-19: CI trimmed: no Telegram message, no apt step (the runner already has wget,
  zip and zstd), and the toolchains are cached under a key naming their release, so they
  are downloaded once.
- 2026-10-19: Block devices passed to `storage start` get the SELinux check too, before
  anything changes: on the a166p `/dev/block/dm-56` (`dm_device`) is refused with its
  label and a hint to set SELinux permissive by hand, and the port is never taken. Permissive SELinux,
  globally or for the kernel domain, no longer counts as a denial anywhere (it used to
  refuse `dvd` mode and relabel files needlessly). Whether to serve a mounted partition
  stays the user's call.
- 2026-10-19: Roadmap trimmed: no Raspberry Pi or Pixel verification (no such hardware
  here; `dummy_hcd` covers mainline configfs), and no Ventoy-style on-PC menu (an image
  picker belongs in a future app). The module install was verified on the a166p:
  `usb-arsenal` is on PATH as `/system/bin/usb-arsenal` after the reboot, and the
  workspace's `bin/usb-arsenal` link resolves to the module's binary.
- 2026-10-20: `hid start --interval N` to make a keyboard poll faster. f_hid hardcodes the
  interrupt endpoint's bInterval (1 ms at high speed, with its own `/* FIXME: Add this field
  in the configfs */`), which is the wall a fast HID typer hits. Added the 5.15 kernel patch
  (`kernel-patches/5.15/0004`) that gives f_hid a writable `interval` attribute, and the
  `--interval` option that writes it on the keyboard function, feature-detected so it warns
  and falls back on a stock kernel. Prompted by typing speed tests with the Quacky
  interpreter: at 1 ms the keyboard tops out near 800 chars/s. Built clean on Fedora; the
  faster poll is not yet built into a kernel or measured on hardware.
- 2026-10-20: measured. Built the patch into the a166p 5.15, flashed it, and typed 816
  characters from the Quacky interpreter over `--hid` into a raw-terminal meter at each
  interval: 4 (1 ms) 884 chars/s, 3 (500 us) 2377, 2 (250 us) 6640, 1 (125 us) 11207, every
  run at 100% accuracy. 12.7x from the stock 1 ms to 125 us, and the gain is purely the
  interval (interval 4 matches the old kernel's ~800). The MT6835 runs the interrupt endpoint
  above the textbook one report per microframe (1.2x to 1.7x), and the knee is around 250 us,
  below which the phone's write path, not the poll, becomes the limit. At interval 1 a longer
  passage (~4900 chars) saturated and crashed the host's terminal emulator: the ceiling is now
  the receiving computer, not the gadget.
- 2026-10-22: `status --json` for the Android app: version, UDC and its state, bound, each
  LUN (file, mode, access), each HID node, and the tether link (function, iface, address,
  IPv6, upstream, gateway). The tether daemon now writes `Net/tether.info` as `key=value`
  lines, which the text and JSON outputs both render. Verified on the a166p with HID, an RW
  image on LUN 0 and an NCM tether live at once, and again after `stop` (`bound:0`); `dmesg`
  clean after every step, and the text `status` reads as before.
- 2026-10-22: the daemon no longer logs `status` or `identity show` (it still runs them): a
  client re-reading status every few seconds filled `usb-arsenald.log` with
  `Running: status --json` and buried the commands that changed something. The Android app
  also reads both directly (`UA_NO_PROXY=1`). Verified on the a166p: relayed `status`,
  `identity show` and `-v status` leave the log as it was, `hid stop` is still logged.
- 2026-10-22: `storage start` takes up to eight IMAGEs, each after its own `--lun` and
  `--mode`, prepared first and loaded in one begin/commit, so the host re-plugs once; the
  relay sends each IMAGE as its own fd (3, 4, ...). One IMAGE keeps the swap in place, and
  options after a lone IMAGE still apply to it. Verified on the a166p: a 2-LUN start (rw and
  disk) gave one pullup and a host with `sda` (rw) and `sdb` (ro) at once; `stop` handed the
  port back; `dmesg` clean. `start` refuses one file on two LUNs when either is writable,
  a failed start leaves no LUN of its own behind, and `--` passes an IMAGE named `-x`
  (verified through the daemon on the a166p).
- 2026-10-22: `tether start --ncm` overrides a profile's `tether_function rndis` (NCM still
  falls back to RNDIS where it is missing or unsafe), and `status --json` gives the link's
  `tx_bytes` and `rx_bytes`, so the app's Tether shows traffic without a root read of its own.
- 2026-10-22: `tether --dns` is checked like the profile's `tether_dns` (IPv4 addresses,
  comma-separated) before it reaches the DHCP server; it was passed through unchecked.
- 2026-10-22: `storage eject` re-plugs to release a host's medium lock, as `start` does, where
  the kernel has no `forced_eject` (before 6.6); it failed with EBUSY. The app's Storage now
  applies LUN by LUN (eject in place, one start for what changed) instead of stop and start.
- 2026-10-23: the app's HID screen (cards into Keys + mouse and Quacky, the interval as
  setup), Keys + mouse (a trackpad, L M R and a full key set written as reports through a root
  `dd` per node, the gamepad stick as the pointer) and a Quacky placeholder. Verified on the
  a166p: the PC lists the gadget keyboard and mouse, the writers run, and an interval change
  applies as `hid start --interval 5`.
- 2026-10-23: `status --json` gives each HID function's `interval`, or `-1` on a stock f_hid
  with no control for it, so the app shows the period the host really gets.
- 2026-10-23: the app's Identity (E7): profiles in `/sdcard/USB-Arsenal/Profiles` made with
  `identity generate` and edited in place through a rename, picked with `identity set`/`unset`
  (at once off the bus, through the Not applied sheet while bound), and Settings regrouped
  into sections parted by rules. Verified on the a166p: a created profile is what
  `identity show` reports, and an apply while bound moves the PC's `lsusb` from
  `18d1:4ee7` to `1d6b:0104`.
- 2026-10-23: Phase 7 written up. The app passed font scale 1.3 (the bottom bar's Stop all
  key grew to fit), reduced motion (every screen still with the animator scale at 0), a
  keyboard, D-pad and gamepad walk (focus now returns to what opened a screen or a sheet, and
  Tab comes round inside a sheet) and a TalkBack audit of the accessibility tree, on the S10.
  Haptics felt right on the S10; the A16 plays only the bind thud, because Samsung scales
  `performHapticFeedback` to nothing there. `docs/app.md` added.
- 2026-10-23: `check` probes the f_hid `interval` attribute (`hid_interval`), so the app shows
  HID's interval as fixed before HID first runs; before, a fresh launch on a stock kernel
  offered the steppers until a running keyboard said otherwise (S10, 4.14). Setup shows its
  steps as dots in place of `< BACK`, and the Controller step's hints cover every UDC state.
- 2026-10-23: GKI kernels build `dummy_hcd` in (`gki_defconfig`), so `/sys/class/udc` lists a
  `dummy_udc.0` beside the real controller on nearly every 5.10+ phone; it is never picked
  unless `--udc` names it, and the app leaves it out of the Controller step. On the M55
  (SM7450, 5.10) the real `a600000.dwc3` leaves the list while the port is a USB host (dwc3
  removes its gadget on the role switch), so `check` and the commands now say so.
- 2026-10-23: Check plays `usb-arsenal check` in a shell, as Root and Backend do, its report the
  output (typed as one block, the marks as `[+]` and `[-]`); `check` prints CD-ROM and the HID
  interval only with the function they need. The panel layout it replaces is gone.
- 2026-10-23: an over-engineering pass, no behaviour change meant. Dead code went (seven
  netlink and two iptables functions, `run_command`, `grep_file`, the unset `UA_SOCKET`
  override, the app's preview kit with ui-tooling), and duplicates became one helper each
  (`write_attr` for four attribute writers, `ua_wait`, `bound()`, `Modifier.dashes`).
  `.clang-format` is `BasedOnStyle: LLVM`, which formats `src/` byte for byte as the dump did.
- 2026-10-24: the app-state audit ([research/06-app-state.md](research/06-app-state.md)):
  a map of the app's state, seven parallel reviews, 38 confirmed findings tracked in
  [app-state-fixes.md](../app-state-fixes.md). The storage report ("storage off" under a
  "bound" bar) came from unordered status writes landing a mid-apply snapshot, or Apply
  deciding from a null status. The fix is the setup architecture: `Gadget/setup.conf` (what
  each function starts with) and `Gadget/running.conf` (what the last start used), written by
  the C side (`src/setup.c`); `setup show|set|reset|revert`; a start with arguments saves them
  and a bare start runs them; `<function> apply` reconciles against the kernel (tether and HID
  in one replug, storage LUN by LUN with an "already serving" check under the lock);
  `status --json` adds `boot_id`, `setup`, `running`, `pending`. The app is cache-first
  (`backend/Cache.kt`), with one ordered status loop, no setup of its own and no `--udc` flag
  (the pick is `setup set udc=`). `tests/dummy_hcd.sh` covers the setup (11 checks on a
  Fedora host). Verified on the a16xm (5.15): the CLI story (start saves, `setup set`,
  `storage apply` ejects LUN 1 in place, `hid apply` changes the interval in one replug), the
  same story through the app (Home's switch, Eject, Back, the Not applied sheet, Apply: Home
  then says `1 UP`, `LUN0 cd.img · disk`, `BOUND`), and a `pm clear` followed by setup and
  relaunch showing the picks, the DNS and the interval set before the wipe.
- 2026-10-24: the audit's other 69 findings, fixed in bulk (every box in
  [app-state-fixes.md](../app-state-fixes.md) ticked, one new one open: the f_hid interval
  patch never restores the default descriptors). Backend: `hid write NODE SIZE`, a writer
  that never blocks on the node and keeps only the newest report while the host reads
  nothing, in place of the app's `dd`; `identity show --json [FILE...]` through config.c's own
  loader, naming a profile link whose file is gone; `status --json`'s `speed`; one 5 s eject
  budget per storage command; the old medium put back when the kernel refuses a new one; the
  daemon re-executing itself when its binary is updated; `status` no longer creating the
  gadget off Android; stdout line-buffered. App: a held DIP look, `focusOn` on every screen,
  faults where nothing moves, Tether's upstream inside its chain node, the Drive's face showing
  what runs, canonical picker paths, the installer's su denial read as no root. Verified on the
  a16xm (5.15): the app's own backend update, storage and HID bound with `speed` high-speed,
  `hid write` from the app's Keys + mouse (one writer per node, gone with HID), `identity show
  --json` both forms, a clean `stop` with no kernel warnings.
- 2026-10-24: the daemon is gone. A code review found that it let any member of the
  `usb-arsenal` group make root open any file, since a saved setup path was reopened by name,
  as root. Now every copy of the binary acts as whoever runs it. The module keeps
  `sepolicy.rule`, the uninstall hand-back and the PATH link. Settings lost Daemon mode, and
  Log shows only the commands' output, with no tabs. `identity set` always links (no copy mode). A
  container runs the binary directly, sharing Android's workspace by bind mount, and tethers
  from Droidspaces' host networking mode. The same round fixed `setup reset FN` wiping the
  controller pick, `hid write` exiting 0 with a report undelivered, and the dummy_hcd test
  reusing a failed run's state.
- 2026-10-25: a saved `tether_net=0` stopped a gateway start before it handed `usb0` over;
  a gateway now always gets its network side, and `--no-net` forgets a saved gateway. Back a
  beat after an edit skipped the Not applied sheet, since a sent edit stopped counting before a
  status read said it was pending; the edit now counts until that read lands. Tether's settings
  are back under Configure. `tests/device.sh` drives the whole app on a phone: 63 checks pass
  on the a16xm, the OpenWrt gateway included.
- 2026-10-25: Settings' Requirements runs Check again, with Back and Done, so a kernel
  update can be checked without reinstalling; App moved below Backend.
- 2026-10-25: themes. Eleven `lcd`/`ink` pairs (DESIGN.md's Colors table), Amber the
  default, picked from a Theme row in Settings' App section and kept across launches. A theme
  is only the pair: the scanline grid is ink at 6%, the window behind Compose is the ground,
  and the bars' icons go light on a negative theme. The icon and the splash stay Amber.
  A shade on a negative theme is 25%, not 50%: the ink is the light colour there, and
  half of it lit the whole screen (seen on Plasma's Keys + mouse page).
  The box over a shade is plain there too, not inverted: the dark colour of the pair.
- 2026-10-25: images live in `/sdcard/USB-Arsenal/Disks`; Storage lists and Pick image takes
  only `.iso .img .bin .raw .ima .dd`, and Create gives a bare name `.img`. Tether's Upstream
  is picked from the interfaces with a default route (Droidspaces' rule); text fields keep only
  what their value can hold, and an invalid Tether value is never sent, so Back drops it.
- 2026-10-25: one log, `Logs/usb-arsenal.log`: every run but the reads (`status`, `check`, `identity show`,
  `hid write`, `version`, `help`) writes its command line and every message there with a timestamp, the tether
  process too (`tether.log` is gone), and the app's Log screen tails it and adds its own faults. `tether start` refuses a gateway cable name already taken in the container
  (VirtualAP's `vaplan0`) instead of reporting a start that serves nothing.
- 2026-10-25: planned Quacky's first payload, a headless Arch install over one cable (storage,
  HID and tether at once), and the Quacky screen under HID: an editor, `.qk` files from a
  dropdown, Dry run and Run. The screens get designed on a canvas before any Kotlin.
- 2026-10-25: Quacky over the patched f_hid, measured on a Linux console: 3256 of 3256
  characters correct at 47197 chars/s (566K WPM). A graphical terminal on the host crashes at
  that rate; the console does not. 75K WPM (6250 chars/s) is the stable rate with no dropped
  characters, and fast enough that typing a whole install config takes about a second.
  The rate is past the poll interval's ceiling (11207 at 125 us) because `--ultra` packs six
  keys per report; `--fast` sends one per report with no delay between them. Both were 100%
  accurate, `--ultra` on a 5000-character lorem ipsum too.
- 2026-10-25: Quacky vendored as a submodule at `external/quacky`, pinned to its v1.2.1 tag
  (which also added `-MMD` header-dep tracking to quacky's Makefile). The app builds it with a
  Gradle `buildQuacky` task and ships `quacky-<arch>` beside `usb-arsenal` in the assets; the
  backend installer lays it in `/data/local/USB-Arsenal/bin/quacky`, `backendState()` checks
  it (missing or changed trips BACKEND BROKEN / update), and `uninstall.sh` removes it. Built
  clean for the four phone arches, then verified on the a16xm: quacky v1.2.1 installed
  beside usb-arsenal, runs, and a missing quacky trips BACKEND BROKEN then reinstalls.
- 2026-10-25: a process asleep on `/dev/hidgN` across an unbind panicked a Galaxy A13 (4.19.198)
  and a Pixel 5: f_hid frees its state on unlink while the node is open, and resets its wait
  queues on bind. Reproduced on the M62 (4.14.356) with a `cat` reader pinned to one CPU, then
  fixed: every unbind of our gadget kills the holders (`ua_hid_evict`), one `/proc` pass of
  about 53 ms on 16k fds, logged only as `[DEBUG]`. The same probes, plus a storage rebind with
  HID kept, survive. Write-up in [research/07](research/07-f_hid-open-node.md).
- 2026-10-27: the app's trackpad became a laptop touchpad, libinput's rules in a pure Kotlin
  state machine (`Touchpad.kt`, a JVM test beside it): one, two and three finger taps, the tap's
  button held 300 ms so a finger back drags with it and lifts to let go, two-finger scroll on
  both axes, pinch as Ctrl and the wheel, a speed ramp on the pointer. The backend's
  mouse report grew a fifth byte, the Consumer page's AC Pan, for the sideways scroll.
- 2026-10-29: `check` on a Galaxy A01 (4.9.227) said no mass_storage. The kernel's
  `CONFIG_USB_CONFIGFS_UEVENT` code registers `/sys/class/android_usb/f_mass_storage` for every
  mass_storage instance, so the second one, ours, fails in `device_create()` with EEXIST and the
  mkdir with ENODEV. `kernel-patches/` now shares the device between instances (4.9, 4.19, the
  sm8550 5.15 variant; the device unregisters with the instance that made it, and the error path
  no longer `device_destroy()`s by devt 0), and `check` names the patch when Android's device is
  there. Verified on the A01 only as far as the dmesg trace; the patched kernel is not built yet.
- 2026-10-29: NCM tethering panicked the Galaxy A01 (4.9.227) in a softirq: `eth_start_xmit`
  from `ncm_tx_tasklet`, NULL at 0xd8, which is `skb->data`. f_ncm's timer flush calls
  `ndo_start_xmit` with a NULL skb on purpose and mainline's CDC filter block is guarded by
  `skb &&`; the Qualcomm 4.9 `u_ether` (a015f, a015g, t295; the 3.18 t385 too) dropped the
  guard when it added the `RMNET_MODE_LLP_IP` test. `kernel-patches/4.9/0013` and the t295
  variant put it back. Found by reading the source at the trace; not yet run on the patched
  kernel.
- 2026-11-03: `src/` split into modules, no code changed. The vendored network code now
  mirrors Droidspaces' files (`net/nl/`, `net/ipt/`, `net/dhcp/`), so a re-sync diffs file
  against file; `tether.c` became `gadgets/tether/` after VirtualAP's modes (`routed.c`,
  `gateway.c`, `monitor.c`), and `storage.c` lost `image.c`. Every function body hashes the
  same, the imports are unchanged on aarch64, and the old and new binaries gave the same
  output over 42 commands on x86_64 and the same storage, NAT, gateway (into a throwaway
  namespace) and HID run on the a166p, with no kernel warnings.
- 2026-11-04: Every string the app shows moved into `res/values/strings.xml` and `plurals.xml`
  (284 strings, 3 plurals), two Weblate components, the same layout as Droidspaces. Kotlin reads
  them through `str()` and `plural()`, the JVM tests through `XmlStrings`. The English text is
  unchanged. `says()` uses a whole phrase per function instead of putting the command's English
  word into a translated sentence. `generateLocaleConfig` puts the app in Android 13's per-app
  language list once a translation lands. App()'s root-denial reset now runs in `onCreate`, as
  lint rejects a `remember` that returns Unit and an effect would come too late.
- 2026-12-03: Ventoy on an `rw` drive boots images through the gadget: Ventoy 1.1.17 on a
  32 GB sparse `rw` image booted the Tails 7.18 image to its desktop on the MSI laptop's UEFI.
  1.1.18 stopped it with `unaligned pointer`, a GRUB regression in Ventoy itself
  (ventoy/Ventoy#3772, fixed on its master by `06037474` and `32df278c`); the image read back
  from the gadget matched Tails' published sha256, so the data path was clean. CorePlus failed
  under UEFI because its El Torito catalog has no EFI entry. Documented in `recipes.md`.
- 2026-12-03: User docs split by job, after Droidspaces' layout: `app.md` is the app guide in
  screen order (Quacky was missing), the new `recipes.md` holds the step-by-step projects
  (booting from an ISO, a whole install, a pen drive, Ventoy), `usage.md` is the command line
  reference with the JSON formats in one section, and every user page ends in Previous/Next.
- 2026-12-09: Kernel patches for Samsung 5.10 (#12) and for 6.1 (#11). Samsung's 5.10 trees
  dropped upstream's two CD-ROM fixes for their own `_SUPPORT_MAC_` READ TOC, so the DVD patch
  missed its context. `5.10/samsung` re-applies the Mac and Windows fixes over it (the TOC code
  then matches Samsung's own 6.1 tree byte for byte), rebases the DVD patch and adds the
  android_usb share patch these `CONFIG_USB_CONFIGFS_UEVENT` trees also need. The MediaTek A075M
  tree differs only in blank lines next to two hunks, so those hunks carry a shorter, symmetric
  context (GNU patch anchors an asymmetric one at the file's start) and one set gives every tree
  the file a set of its own would. `6.1` is the 5.15 set, and `6.1/samsung` rebases DVD and share
  on Samsung's 6.1. The S908E (5.10.236) gadget objects build clean with `-Werror`; the 6.1 sets
  are apply-tested only. Stable 5.10.253, 5.15.203, 6.1.169 and 6.6.135 already carry the f_hid
  "move inits" fix, so `git am --skip` it there.
- 2026-12-09: f_hid interval 0 did not restore the default. The patch wrote the shared endpoint
  descriptors only for a nonzero interval, so the last value stuck: the app's 1000 us ran at
  500 us after a 500 us run (Quacky's lab typed 982 keys/s in plain mode, past 1 ms's 500), and
  the mouse, never given one, took the keyboard's last value. Seen on the a16xm (5.15) and the
  S10 5G (4.14) by reading the host's `lsusb -v`. The five patches now write the descriptors on
  every bind, `?: 4` at high and super speed and `?: 10` at full speed, as mainline's
  ea34925f5b2e does; regenerated from each version's own preimage, the later f_hid patches still
  apply, and `f_hid.o` builds with `-Werror` on 4.9 and 5.10. The backend no longer relies on it:
  every start writes `4` where no interval was asked, the mouse included.
- 2026-12-09: Quacky's Options sheet picks the host's keyboard layout (`US` / `DE`), passed as
  quacky's `--layout`, after PR #3 by Lycidias93. On the S10 the app's dry run echoes
  `--layout DE`, the choice survives a restart, and Tab reaches both segments; quacky's own
  reports differ as they should (`y` 0x1c on US, 0x1d on DE, `@` AltGr+Q on DE). The Keys tab's
  layout, and PR #3's typing pace changes, are left for later.
- 2026-12-10: The DVD patch broke a GKI kernel's module ABI. Its `cd_as_dvd:1` sat in the middle
  of `struct fsg_lun`'s flags, which moved every flag after it and changed the symbol CRC of 16
  exported `fsg_lun_*`, `fsg_show_*` and `fsg_store_*` functions; the a166p's own vendor module
  `usb_meta.ko` imports only `fsg_common_*` ones, which kept theirs, so the phone never showed it.
  The eight GKI copies (5.10, 5.15, 6.1, 6.6, 6.12 and their variants) now put the flag after
  `nofua`, inside `#ifndef __GENKSYMS__`: the a166p (5.15.167) built with it, plus Droidspaces,
  Baseband Guard, ntsync, BBRv3 and the qdiscs, and kept all 18,959 CRCs. Each header hunk was
  regenerated from its own preimage (mainline 5.15, 6.1 and 6.6 by blob hash, Android's 6.12);
  the 5.15 and Samsung 5.10 patches apply whole to the a166p and S908E trees. The 4.x copies keep
  the flag where it was: those kernels have no module ABI to keep.
- 2026-12-12: Each drive is named after its image. With no `storage_inquiry` in the profile, a
  LUN's SCSI inquiry is a blank vendor, the image's name (extension cut) as the 16-character
  product, and a blank revision. An MSI laptop's UEFI boot menu listed the a166p's two drives as
  `minios-trixie-xf` and `ventoy` instead of `Linux File-Stor Gadget0515` twice.
- 2026-12-12: No ADB function in our gadget, decided against after reading the kernel's FunctionFS
  and AOSP adbd: adbd closing `ep0` on every host reset unbinds the gadget it is in, so a PC
  booting from a served drive would lose it mid-boot. Reasons in architecture.md, "No ADB in our
  gadget".
- 2026-12-12: One bind for several functions, and tether changes without a replug. Turning
  tethering on while a PC ran Alpine from our drive crashed it: configfs refuses to link a
  function into a bound gadget (`config_usb_cfg_link()`, `EINVAL` while `udc_name` is set), so
  every function added later unbinds the whole device and the host loses its root disk.
  `usb-arsenal start storage tether hid` now binds once for all of them, each function split
  into prep (everything that can fail before the gadget is touched), stage and serve
  (`struct ua_part`). `tether apply` replugs only when the host must see the device again
  to renew its lease (a host asks only on a new enumeration, and a short carrier blip does
  not make every DHCP client ask): NCM against RNDIS, or a new address, DNS or gateway while
  served. DHCP and NAT on or off restart the daemon on the same link, taken down while
  nothing is served, and `net_down` now removes the IPv4 address it added and flushes IPv6.
  The app's side is being designed first.
- 2026-12-12: The app picks, then starts once. With the port Android's, Home's switches pick and the
  bar's Start runs `start <picks>`; bound, a Tether or HID flip with a drive served asks first. A
  tether apply that keeps the link shows Applying only once it has run 400ms, then for 1s at least:
  on the a166p it ends in about 30ms, and an Applying drawn for three frames read as a flash.
