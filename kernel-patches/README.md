# Kernel requirements

`usb-arsenal check` asks the running kernel what it can do. This page says what a kernel
needs built in for each feature, and which patches in this folder a feature needs on which
kernel versions.

## Options

| Option | Needed for |
|---|---|
| `CONFIG_USB_CONFIGFS` | everything: the gadget interface (a 3.18 kernel built with the legacy android gadget instead needs a rebuild) |
| a peripheral-capable UDC driver | everything |
| `CONFIG_USB_CONFIGFS_MASS_STORAGE` | `storage` |
| `CONFIG_USB_CONFIGFS_F_HID` | `hid` |
| `CONFIG_USB_CONFIGFS_NCM` | `tether` |
| `CONFIG_USB_CONFIGFS_RNDIS` | `tether --rndis` (gone from GKI after 5.10) |
| `CONFIG_IP_NF_NAT`, `CONFIG_IP_NF_TARGET_MASQUERADE` | `tether` NAT |

Modules work too: the kernel loads `usb_f_<name>` when the function directory is created.

As one fragment to merge into a defconfig (`scripts/kconfig/merge_config.sh` or appended to
the defconfig):

```sh
# USB gadget functions for USB Arsenal
# https://github.com/ravindu644/USB-Arsenal
CONFIG_USB_CONFIGFS=y
CONFIG_USB_CONFIGFS_MASS_STORAGE=y
CONFIG_USB_CONFIGFS_F_HID=y
CONFIG_USB_CONFIGFS_NCM=y
CONFIG_USB_CONFIGFS_RNDIS=y

# NAT for tether
CONFIG_IP_NF_NAT=y
CONFIG_IP_NF_TARGET_MASQUERADE=y
```

## Patches

Each `<version>/` folder holds `git format-patch` exports for that kernel version. Apply a
folder in order:

```sh
cd /path/to/kernel
git am /path/to/USB-Arsenal/kernel-patches/<version>/*.patch
```

A variant subfolder inside a version holds the patches rebased on a tree whose mass storage
code differs, Samsung's for example; take the one that applies cleanly, then the version
folder's f_hid patches. A tree from 5.10.253, 5.15.203, 6.1.169 or 6.6.135 on already has the
first f_hid rebind fix: when `git am` stops on it, `git am --skip` and go on.

| Patch | Recommended for | Kernels |
|---|---|---|
| configfs: allow creating more than one gadget | running at all: without it a second gadget fails to be created, and `check` names the patch | [4.14](4.14/0001-usb-gadget-configfs-allow-creating-more-than-one-gad.patch), [4.19](4.19/0001-usb-gadget-configfs-allow-creating-more-than-one-gad.patch) |
| configfs: support mainline gadget bring-up alongside Android | running at all: without it a hand-built gadget never binds | [4.14](4.14/0002-usb-gadget-configfs-support-mainline-gadget-bring-up.patch), [4.19](4.19/0002-usb-gadget-configfs-support-mainline-gadget-bring-up.patch) |
| configfs: unregister the gadget's own android device | keeping Android's USB alive: without it removing any gadget kills Android's own until a reboot (USB Arsenal never removes its gadget, so it avoids the bug either way) | [4.9](4.9/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [variant](4.9/t295/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [5.10](5.10/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [variant](5.10/samsung/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [5.15](5.15/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [variant](5.15/sm8550/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [6.1](6.1/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [variant](6.1/samsung/0001-usb-gadget-configfs-unregister-the-gadget-s-own-andr.patch), [6.6](6.6/0001-usb-gadget-android_configfs_uevent-unregister-the-ga.patch); part of the first patch on 4.14 and 4.19 |
| f_ncm: fix Samsung's changes for a second instance | `tether` over NCM: without it `tether` uses RNDIS on a kernel with Samsung's NCM extras | [4.9](4.9/0002-usb-gadget-f_ncm-fix-Samsung-s-changes-for-a-second-.patch), [variant](4.9/t295/0002-usb-gadget-f_ncm-fix-Samsung-s-changes-for-a-second-.patch), [4.14](4.14/0003-usb-gadget-f_ncm-fix-Samsung-s-changes-for-a-second-.patch), [4.19](4.19/0003-usb-gadget-f_ncm-fix-Samsung-s-changes-for-a-second-.patch) |
| f_mass_storage: CD-ROM emulation for Mac OS X and Windows | `storage --mode cdrom` on Windows: without it Windows never mounts the disc | two patches each: [4.9](4.9/0003-usb-gadget-f_mass_storage-Make-CD-ROM-emulation-work.patch), [4.14](4.14/0004-usb-gadget-f_mass_storage-Make-CD-ROM-emulation-work.patch), [4.19](4.19/0004-usb-gadget-f_mass_storage-Make-CD-ROM-emulation-work.patch), the [4.9 variant](4.9/t295/0003-usb-gadget-f_mass_storage-Make-CD-ROM-emulation-work.patch) and the [5.10 variant](5.10/samsung/0002-usb-gadget-f_mass_storage-Make-CD-ROM-emulation-work.patch) (other 5.10 and up have them) |
| f_mass_storage: emulate a DVD-ROM for big CD-ROM images | `storage` with an image over 2.36G: without it the host reads a truncated disc (`--mode dvd` does not need it) | [4.9](4.9/0005-usb-gadget-f_mass_storage-emulate-a-DVD-ROM-for-big-.patch), [variant](4.9/t295/0005-usb-gadget-f_mass_storage-emulate-a-DVD-ROM-for-big-.patch), [4.14](4.14/0006-usb-gadget-f_mass_storage-emulate-a-DVD-ROM-for-big-.patch), [4.19](4.19/0006-usb-gadget-f_mass_storage-emulate-a-DVD-ROM-for-big-.patch), [5.10](5.10/0002-pikvm-msd-dvd-support.patch), [variant](5.10/samsung/0004-usb-gadget-f_mass_storage-emulate-a-DVD-ROM-for-big-.patch), [5.15](5.15/0002-pikvm-msd-dvd-support.patch), [variant](5.15/sm8550/0002-usb-gadget-f_mass_storage-emulate-a-DVD-ROM-for-big-.patch), [6.1](6.1/0002-pikvm-msd-dvd-support.patch), [variant](6.1/samsung/0002-usb-gadget-f_mass_storage-emulate-a-DVD-ROM-for-big-.patch), [6.6](6.6/0002-pikvm-msd-dvd-support.patch), [6.12](6.12/0001-pikvm-msd-dvd-support.patch) |
| f_hid: free the HID state only when /dev/hidgN closes | `hid`: without it a process holding a node when HID stops can panic the kernel (USB Arsenal closes such processes first) | three patches each: [4.9](4.9/0006-usb-gadget-f_hid-fix-f_hidg-lifetime-vs-cdev.patch) (the variant too), [4.14](4.14/0008-usb-gadget-f_hid-fix-f_hidg-lifetime-vs-cdev.patch), [4.19](4.19/0007-usb-gadget-f_hid-fix-f_hidg-lifetime-vs-cdev.patch) before 4.19.270 (later 4.19 and 5.10 and up have them) |
| f_hid: keep its queues and cdev across a rebind | `hid`: without it a process holding a node across a re-plug can panic the kernel (USB Arsenal closes such processes first) | two patches each, after the three above where those apply: [4.9](4.9/0009-usb-gadget-f_hid-move-list-and-spinlock-inits-from-b.patch), [4.14](4.14/0011-usb-gadget-f_hid-move-list-and-spinlock-inits-from-b.patch), [4.19](4.19/0010-usb-gadget-f_hid-move-list-and-spinlock-inits-from-b.patch), [5.10](5.10/0004-usb-gadget-f_hid-move-list-and-spinlock-inits-from-b.patch), [5.15](5.15/0005-usb-gadget-f_hid-move-list-and-spinlock-inits-from-b.patch), [6.1](6.1/0004-usb-gadget-f_hid-move-list-and-spinlock-inits-from-b.patch) (the variants too), [6.6](6.6/0003-usb-gadget-f_hid-move-list-and-spinlock-inits-from-b.patch) (6.12 has them) |
| f_mass_storage: share the android_usb device between instances | `storage` on a kernel with `CONFIG_USB_CONFIGFS_UEVENT`: without it a second mass_storage instance fails to be created, since Android's instance holds `/sys/class/android_usb/f_mass_storage`, and `check` reports no mass_storage | [4.9](4.9/0012-usb-gadget-f_mass_storage-share-the-android_usb-devi.patch), [4.19](4.19/0012-usb-gadget-f_mass_storage-share-the-android_usb-devi.patch), the [5.10 variant](5.10/samsung/0005-usb-gadget-f_mass_storage-share-the-android_usb-devi.patch), the [5.15 variant](5.15/sm8550/0003-usb-gadget-f_mass_storage-share-the-android_usb-devi.patch), the [6.1 variant](6.1/samsung/0003-usb-gadget-f_mass_storage-share-the-android_usb-devi.patch) |
| u_ether: don't dereference a NULL skb in the CDC filter | `tether` over NCM on a Qualcomm 4.9 kernel: without it the phone panics as soon as the NCM link carries traffic | [4.9](4.9/0013-usb-gadget-u_ether-don-t-dereference-a-NULL-skb-in-t.patch), [variant](4.9/t295/0006-usb-gadget-u_ether-don-t-dereference-a-NULL-skb-in-t.patch) |
| f_hid: writable bInterval configfs attribute | `hid --interval`: without it the keyboard is polled at the kernel's default 1 ms. Had its first version, which kept the last interval for every later function? `git revert` that, then `git am -3` this one | [4.9](4.9/0011-usb-gadget-hid-add-a-writable-bInterval-configfs-att.patch) (the variant too), [4.14](4.14/0007-usb-gadget-hid-add-a-writable-bInterval-configfs-att.patch), [5.10](5.10/0003-usb-gadget-hid-add-a-writable-bInterval-configfs-att.patch), [5.15](5.15/0004-usb-gadget-hid-add-a-writable-bInterval-configfs-att.patch), [6.1](6.1/0003-usb-gadget-hid-add-a-writable-bInterval-configfs-att.patch) (the variants too) |

USB Arsenal reads whether a patch is there and never probes, since probing is what panics an
unpatched kernel: `check` shows whether a gadget of our own can be created, `tether` picks
RNDIS when Samsung's NCM extras are there without the f_ncm fix, and `hid --interval` warns
when the attribute is missing.
