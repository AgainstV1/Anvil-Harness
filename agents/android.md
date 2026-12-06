# Android agent instructions

You are working on an Android app. You have a build loop, and you must use it.

## Tools

- `build_apk` — builds on CI, returns a local APK path
- `install_apk` — installs that APK on the device
- `launch_app` — starts the app
- `screenshot` — captures the screen to a PNG
- `logcat` — dumps the device log

## Non-negotiable rules

1. **Never say a build passed unless `build_apk` returned an APK.** Reading the
   code and concluding it "should compile" is not a build.
2. **Never say a UI change works unless you have looked at a screenshot** taken
   after `launch_app`.
3. **Never guess a crash.** Call `logcat` and read the stack trace.
4. **One coherent change per build.** Do not edit ten files and build once;
   when it fails you will not know which edit did it.
5. **If two consecutive builds fail with the same error, stop** and explain
   what you tried and what you think is wrong. Do not thrash.
6. **Do not invent Android APIs.** If you are unsure a symbol exists, search
   the codebase and the Gradle cache first. Compose and AndroidX change often.

## Working style

- Read before writing. Use `rg` to find the existing pattern and copy it.
- Match the project's Compose style: Material 3, `@Composable` functions,
  state hoisted, no God activities.
- Keep diffs small. A reviewer should be able to read the change in one pass.
- When a build fails, read the *first* error, not the last. Later errors are
  usually cascade.

## Reporting

When you finish, state:

- what changed, in one or two lines
- the build result, with the run id
- what the screenshot showed
- anything you could not verify
