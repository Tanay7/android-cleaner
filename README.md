# Lean Cleaner

A storage cleaner for Android 16 and 17 that is careful about what it deletes. It brings four apps together and uses the look of Budget Tracker: **Kraft paper** with a **Teal** accent by default, or any of its 58 backgrounds and 52 accent colours:

| From | What it brings |
|---|---|
| [SD Maid SE](https://github.com/Tanay7/sdmaid-se) | The junk knowledge: its database of folders for 3,000+ apps (to find **leftovers of removed apps**), its app junk rules (crash logs, ad and tracking caches, hidden caches) and its system cleaner filters (thumbnails, temporary files, logs, junk from computers, trash, LOST.DIR, empty folders and files) |
| [Photo Cleaner](https://github.com/Tanay7/Android-Duplicate-finder) | The whole app (version 1.1), built in as File Explorer has it: in the folders you choose, **identical copies** of photos and videos, **look-alike photos** (resized, saved again, turned, mirrored or cropped), **burst shots** and **blurry, dark and badly exposed photos**, to swipe through and choose which to keep |
| [File Explorer](https://github.com/Tanay7/Android-File-explorer) | **Storage by size**, folder by folder, the **largest files**, **identical files** of any kind (same size, then a sample of the content, then a SHA-256 of all of it), **chat media** (WhatsApp, Telegram, Viber), the **bin** with put back, cleaning on a schedule (Storage Sense) and telling Android's media index what was deleted |
| [Budget Tracker / Task Tracker](https://github.com/Tanay7/android-task-tracker) | The look: the **Kraft paper** background (the default) and Budget Tracker's other 57 backgrounds (classic, light and pastel, dark, high contrast) by the same numbers, its 52 accent colours, rounded outlined cards, the gradient hero card with its ring, and the pill navigation bar |

The screen tests draw every screen, in Kraft paper, Walnut and Mint, and the theme picker, to `docs/screenshots` (CI keeps them as the `screen-tests` artifact; the device test keeps real screenshots from Android 16 and 17 emulators).

## What it does

- **Home**: how full the phone is, and one button that cleans the junk that is safe to clean (the safe kinds you haven't unticked in Junk). It also shows which folders take the most space, and opens every tool.
- **Junk**: every kind of junk it found, largest first. The safe kinds are ticked for you. The others wait until you have looked at them, because they may hold things you want:

  | Safe, ticked for you | Look first |
  |---|---|
  | App junk (SD Maid SE's rules) · Thumbnail caches · Temporary files more than a day old · Logs (never in your own folders) · Junk from computers (Thumbs.db, .DS_Store, \_\_MACOSX…) · Installers of apps you already have installed | Leftovers of removed apps · Empty folders · Trash (Android's, other apps' recycle bins, a computer's) · LOST.DIR fragments · Other installers · Empty files · Old downloads · Chat media ("WhatsApp · Videos", never chat backups) · The bin |

  You can tick or untick a whole kind or a single item, and open, share or protect any item.
- **Duplicates**: files of the same size are first compared by samples from their start, middle and end, and then by a SHA-256 hash of all their bytes. In each group every copy is ticked except one. The copy kept is the original: one in the camera folder or your own folders comes before one in Download, a chat app's media or a file named "(1)" or "copy", and after that the oldest copy wins.
- **Files**: your storage folder by folder, biggest first, with the sizes from the last scan, so nothing is measured twice. It also lists the largest files on the phone (10 MB and up). You can open, share, protect or delete anything.
- **Apps**: apps sorted by size, cache size or how long ago you last used them. From there you can open an app's page in Settings, uninstall it, or ask Android to clear every app's cache in shared storage (Android/data) at once.
- **Bin**: your own files (duplicates, large files, old downloads, leftovers, chat media, other installers, anything you delete from Files) wait in a bin for a week before they go for good; a month, or off, in Settings. Junk that apps make again (caches, thumbnails, temporary files, logs) is deleted at once, since freeing that space is the point. Moving to the bin is a rename on the same volume, so it takes no time whatever the size. Every report has Undo, and the bin is listed in Junk, where each item says where it came from and can be put back (under a new name if something took its place).
- **Clean automatically** (in Settings, off unless you turn it on): once a day or a week, while the battery isn't low, as File Explorer's Storage Sense does. It deletes only the safe kinds you have ticked, never one that waits for a look, and empties what has waited its days in the bin, with the same checks as cleaning by hand, on two threads so the phone stays responsive. Home and Settings say when it last ran and what it freed; there's no notification.
- **Photo Cleaner**: in the folders you choose, identical copies of photos and videos, look-alike photos, burst shots and blurry, dark and badly exposed photos. Each group suggests the copy to keep and ticks only sure duplicates; ticked files go to Android's trash, where they stay for 30 days, and Undo brings them back.
- **Theme and colours** (in Settings): Budget Tracker's 58 backgrounds in its three groups and its 52 accent colours, with a preview. Kraft paper and Teal are the defaults, and "Like the phone" is Kraft paper by day and Walnut at night. Picking a background keeps your accent, and the accent it was made with is one tap away. Text in the accent is darkened (or lightened) just enough to read on every background, at 4.5:1 or better.

## How it keeps your files safe

- **Only shared storage.** Nothing outside the storage volumes is ever touched, and neither is a volume itself.
- **Android's folders stay.** That means `Android`, `Android/data`, `Android/obb` and `Android/media`, and the standard folders themselves (DCIM, Download, Pictures, Music…). What is *in* the standard folders and `Android/media` can still be cleaned; Android keeps `Android/data` and `Android/obb` closed to other apps.
- **Protected folders and files** (you add them from any item's menu) are never offered and never deleted, and neither is anything inside them: not as junk, not among the largest files, not as duplicates. A folder that holds a protected one is never deleted either.
- **Checked again right before deleting.** A file is deleted only if it is still the same file the scan saw, with the same size and the same time. A file that changed since the scan stays. An empty folder goes only if it is still empty.
- **Links are never followed.** A link is removed as a link, and a path that leads through a link is refused.
- **Leftovers follow SD Maid SE's rules.** A folder is a leftover only when none of its owners is installed and nothing in it belongs to an installed app. Folders that may hold your own work, or that several apps share, are offered only when you switch that on in Settings. If the list of installed apps can't be read, nothing is called a leftover.
- **Duplicates never lose the file.** Right before deleting, copies go only from groups where a copy you kept is still there, with the same size and the same time.
- **It asks before deleting.** Every deletion first shows a dialog with the count, the size and whether they go to the bin or for good, and then a report: what was freed, what was moved to the bin, what was left alone and what couldn't be deleted.
- **The bin never loses a file.** Each item's note (where it was, when, its size) is written before it moves; one that can't be moved stays where it was and is reported, and is never deleted for good instead. Galleries skip the bin (`.nomedia`).
- **Android's media index is told.** After every clean the deleted paths go to Android's media scanner, as File Explorer does, so no gallery shows a photo that isn't there any more.

## Light and fast

- **No libraries** in the APK: only the Android framework and Kotlin. Photo Cleaner has no libraries either.
- **No internet permission.** The app can't go online, so nothing on your phone leaves it, and there are no ads or tracking.
- **One walk for everything.** A single parallel pass over the storage (a fork/join pool, reading file details without following links) collects the junk, the leftovers, the folder sizes and the largest files together. The phone and a memory card are read at the same time. Which rules can apply is worked out once for each folder, not for each file. After a clean, the deleted items are taken out of the results, so the app doesn't scan again (unless something had changed or couldn't be deleted).
- **Nothing slow on the screen's thread.** Lists reuse their rows, pictures are loaded on two background threads (newest first) into a small cache, folders and copies are looked at in the background, and while something runs only its progress is redrawn, four times a second.

## Access it asks for

| Access | Why |
|---|---|
| All files | To find and delete junk anywhere in shared storage |
| See all apps | To tell which folders belong to apps that were removed |
| Usage access (optional) | App sizes, caches and when you last used each app |
| Ask to delete apps | Android's own uninstall dialog |
| Run at startup | Only so an automatic cleanup you turned on stays scheduled after the phone restarts |
| Photos and videos (Photo Cleaner only) | Asked for when you tap Allow access in Photo Cleaner, to list and compare your photos and videos (with their original bytes, not copies with the place a photo was taken blanked out) |
| Work in the background and keep the phone awake (Photo Cleaner only) | Only while a photo scan you started is running, so it finishes with the screen off |
| Notifications (Photo Cleaner only) | Asked for once, before the first photo scan, to show its progress while the app is closed |

## Building

You need JDK 21 and the Android SDK (platform 37).

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease
```

The tests run the real scanner, deleter and duplicate finder on temporary folders. They also open every screen under Robolectric on a phone filled with fake files, draw it to `docs/screenshots`, and run a clean through the real buttons and confirm dialog. Others check that what an older version (or a damaged file) left in the app's settings and fingerprints is carried over or started again. CI runs the same build, then installs the APK on Android 16 and 17 emulators, cleans real junk there, checks that only junk went, installs the app over itself as an update would, and explores it with monkey.

The APK is signed with a committed key, so new builds install over old ones. That key is only meant for sideloading: sign with your own key before publishing the app in a store.

## Credits and licence

Lean Cleaner is free software under the **GNU GPL v3** (see [LICENSE](LICENSE)), the same licence as SD Maid SE, whose rule data it includes.

- Junk rules and the leftovers database: [SD Maid SE](https://github.com/d4rken-org/sdmaid-se) by darken, GPL-3.0.
- Photo Cleaner, File Explorer and the Kraft paper theme from Budget Tracker / Task Tracker are Tanay7's apps.
