# Paint Shelf

Android app to catalog hobby and craft paints by barcode.

- `src/`: the app (HTML, JS, paint catalog)
- `android/`: Android wrapper and build script
- `web/`: files the installed app downloads as updates

To release an update: change `src/`, raise `android/VERSION`, run `android/build.sh`, copy `android/assets/` to `web/`, commit and push.

The signing key is not in this repository.
