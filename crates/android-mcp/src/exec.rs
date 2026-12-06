//! Thin async wrapper over `tokio::process::Command`.
//!
//! Every tool shells out to a real binary (`gh`, `adb`, `apksigner`). We keep the
//! wrapper small and always kill the child on timeout so a hung build cannot
//! wedge the agent session.

use anyhow::{anyhow, Result};
use std::process::Stdio;
use std::time::Duration;
use tokio::process::Command;

pub struct Output {
    pub code: i32,
    pub stdout: String,
    pub stderr: String,
}

/// Run a command, capture text output, and hard-timeout after `timeout_secs`.
pub async fn run(
    program: &str,
    args: &[String],
    cwd: Option<&str>,
    timeout_secs: u64,
) -> Result<Output> {
    let mut cmd = Command::new(program);
    cmd.args(args)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .kill_on_drop(true);
    if let Some(dir) = cwd {
        cmd.current_dir(dir);
    }

    let child = cmd
        .spawn()
        .map_err(|e| anyhow!("could not start `{program}`: {e}"))?;

    let out = tokio::time::timeout(Duration::from_secs(timeout_secs), child.wait_with_output())
        .await
        .map_err(|_| anyhow!("`{program}` timed out after {timeout_secs}s"))?
        .map_err(|e| anyhow!("`{program}` failed to run: {e}"))?;

    Ok(Output {
        code: out.status.code().unwrap_or(-1),
        stdout: String::from_utf8_lossy(&out.stdout).into_owned(),
        stderr: String::from_utf8_lossy(&out.stderr).into_owned(),
    })
}

/// Run a command and return raw bytes. Used for `adb exec-out screencap -p`,
/// which emits a PNG on stdout.
pub async fn run_bytes(
    program: &str,
    args: &[String],
    timeout_secs: u64,
) -> Result<Vec<u8>> {
    let mut cmd = Command::new(program);
    cmd.args(args)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .kill_on_drop(true);

    let child = cmd
        .spawn()
        .map_err(|e| anyhow!("could not start `{program}`: {e}"))?;

    let out = tokio::time::timeout(Duration::from_secs(timeout_secs), child.wait_with_output())
        .await
        .map_err(|_| anyhow!("`{program}` timed out after {timeout_secs}s"))?
        .map_err(|e| anyhow!("`{program}` failed to run: {e}"))?;

    if !out.status.success() {
        return Err(anyhow!(
            "`{program}` exited {}: {}",
            out.status.code().unwrap_or(-1),
            String::from_utf8_lossy(&out.stderr).trim()
        ));
    }
    Ok(out.stdout)
}

/// Keep only the last `n` lines of a possibly enormous log.
pub fn tail_lines(s: &str, n: usize) -> String {
    let lines: Vec<&str> = s.lines().collect();
    let start = lines.len().saturating_sub(n);
    lines[start..].join("\n")
}
