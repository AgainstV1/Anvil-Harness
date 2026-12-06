# android-harness

Give any coding agent a real Android build loop: edit Kotlin, build on GitHub
Actions, install on a device, screenshot it, read the crash log, fix it.

Two Rust binaries:

- `android-mcp` — MCP server exposing `build_apk`, `install_apk`,
  `launch_app`, `screenshot`, `logcat`, `sign_apk`
- `harness` — ACP client that spawns an agent, attaches the tool pack, sends
  one prompt, streams the session

Read [ARCHITECTURE.md](ARCHITECTURE.md) first. It explains why this is an ACP
client instead of a new model loop, and the terms-of-service limits on using a
Gemini subscription.

## Build

```sh
cargo build --release
```

Binaries land in `target/release/`.

## Wire it to your repo

1. Copy `.github/workflows/android-build.yml` into the Android repo.
2. Make sure the workflow can run: `gh workflow list --repo owner/repo`.
3. Export the defaults the MCP server reads:

```sh
export HARNESS_REPO=owner/repo
export HARNESS_WORKFLOW=android-build.yml
export HARNESS_REF=main
export GEMINI_API_KEY=...        # API-key path
```

## Run

API-key path, with any provider-agnostic ACP agent:

```sh
./target/release/harness \
  --agent "opencode acp" \
  --cwd ~/src/atelier \
  --mcp "$PWD/target/release/android-mcp" \
  --prompt "Add a settings screen. Build it, install it, screenshot it, and
            keep going until the screenshot shows the new screen."
```

Subscription path, with Google's official ACP binary:

```sh
./target/release/harness --agent "antigravity-acp" ...
```

## Register the MCP server directly

Any MCP client can use `android-mcp` on its own:

```json
{
  "mcpServers": {
    "android": {
      "command": "/abs/path/to/android-mcp",
      "args": [],
      "env": { "HARNESS_REPO": "owner/repo" }
    }
  }
}
```

## Local device

`adb` must see a device or emulator:

```sh
adb devices
```

For an emulator plus a pinned toolchain in one image:

```sh
docker build -t android-harness docker/
docker run --rm -it --privileged -v "$PWD:/work" android-harness
```

`--privileged` is only needed for KVM acceleration; without it the emulator
falls back to software rendering and is very slow.

## Agent instructions

`agents/android.md` is a system prompt tuned for this loop, including the
rules that keep weak models from claiming a build passed when it did not.
