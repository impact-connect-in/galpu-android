# F-Droid submit build plan (draft, nothing submitted)
1. Cut a release without Line test mode: remove LineActivity, LineService, ANSWER_PHONE_CALLS, READ_PHONE_STATE, FOREGROUND_SERVICE(_MICROPHONE) from the manifest, or move them to a `line` product flavor kept out of the submitted build.
2. Set versionName 0.8.0, versionCode 11, tag v0.8.0.
3. Add 2 to 4 phone screenshots to fastlane/metadata/android/en-US/images/phoneScreenshots and a 512x512 icon.png.
4. Test `./gradlew assembleRelease` unsigned on the tag; confirm no *.so or *.aar in git.
5. Open a merge request in fdroiddata with metadata/in.impactconnect.galpu.yml. Needs the owner's OK first. Expect review notes on the feed and model download (possible NonFreeNet anti-feature).
