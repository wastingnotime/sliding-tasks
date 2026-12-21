# Sliding Tasks 0.3.7 internal testing

Google Play Console confirmed version code 10 (0.3.7) was available to internal testers on December 21, 2026. The release includes the landscape editor keyboard fix and the optional daily reminder already on main.

- [Signed GitHub Actions build](https://github.com/wastingnotime/sliding-tasks/actions/runs/50845577799) from source `86d60260e77323d6e46c3dc5fde6bfe23f0e4b77`.
- Bundle SHA-256 `c350237e1fa38135099a4bc5affb33308947089199341de48d087a9529aeae6c`.
- [Play Console release](https://play.google.com/console/u/0/developers/8460748010140158851/app/4975120587850699857/tracks/4701202142750020919/releases/4/details) shows the ReTrace mapping attached and warned that native debug symbols were absent.

The Android 15 emulator received build 10 from Google Play. Android reported
`com.android.vending` as the installer. In landscape, the title field,
Cancel, and Add task were visible and usable above the keyboard with gesture
navigation and with three-button navigation plus a simulated tall cutout.
Cancel discarded the draft in each mode. Both saved QA tasks were visible
in Today after testing. Screenshots are archived locally under
`build/releases/0.3.7/qa/`.
