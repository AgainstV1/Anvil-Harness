//! android-mcp — an MCP server that gives any coding agent a real Android
//! build/verify loop.
//!
//! The agent never needs a local Android SDK. It edits Kotlin, calls
//! `build_apk`, gets a signed-debug APK back from GitHub Actions, installs it
//! on a connected device, screenshots the result and reads `logcat`. The
//! compiler and the device are the verifier; the model is not trusted.
//!
//! Transport: stdio (stdout carries protocol frames, stderr carries logs).

use anyhow::Result;
use rmcp::{
    handler::server::{router::tool::ToolRouter, wrapper::Parameters},
    tool, tool_handler, tool_router, Json, ServiceExt,
};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

mod exec;

use exec::{run, run_bytes, tail_lines};

const DEFAULT_WORKFLOW: &str = "android-build.yml";

fn env_or(name: &str, default: &str) -> String {
    std::env::var(name).unwrap_or_else(|_| default.to_string())
}

// ---------------------------------------------------------------------------
// Tool I/O types
// ---------------------------------------------------------------------------

#[derive(Debug, Deserialize, JsonSchema)]
pub struct BuildApkRequest {
    /// "owner/repo". Defaults to $HARNESS_REPO.
    pub repo: Option<String>,
    /// Workflow file name. Defaults to $HARNESS_WORKFLOW or android-build.yml.
    pub workflow: Option<String>,
    /// Git ref to build. Defaults to $HARNESS_REF or main.
    pub git_ref: Option<String>,
    /// Gradle task. Defaults to assembleDebug.
    pub task: Option<String>,
    /// Hard cap for the whole build, in seconds. Defaults to 1800.
    pub timeout_secs: Option<u64>,
}

#[derive(Debug, Serialize, JsonSchema)]
pub struct BuildApkResult {
    pub run_id: String,
    pub apk_path: String,
    pub artifact_dir: String,
    pub log_tail: String,
}

#[derive(Debug, Deserialize, JsonSchema)]
pub struct InstallApkRequest {
    /// Absolute path to the .apk returned by build_apk.
    pub apk_path: String,
    /// adb serial. Omit when exactly one device is attached.
    pub serial: Option<String>,
}

#[derive(Debug, Deserialize, JsonSchema)]
pub struct LaunchAppRequest {
    /// Android application id, e.g. ai.atelier.app
    pub package: String,
    pub serial: Option<String>,
}

#[derive(Debug, Deserialize, JsonSchema)]
pub struct ScreenshotRequest {
    pub serial: Option<String>,
    /// Where to write the PNG. Defaults to a temp path.
    pub out_path: Option<String>,
}

#[derive(Debug, Serialize, JsonSchema)]
pub struct ScreenshotResult {
    pub png_path: String,
    pub bytes: usize,
}

#[derive(Debug, Deserialize, JsonSchema)]
pub struct LogcatRequest {
    /// How many trailing lines to return. Defaults to 400.
    pub lines: Option<u32>,
    /// Only lines whose tag matches this filter, e.g. "AndroidRuntime".
    pub tag: Option<String>,
    /// Dump the buffer and exit. Defaults to true.
    pub dump: Option<bool>,
    pub serial: Option<String>,
}

#[derive(Debug, Deserialize, JsonSchema)]
pub struct SignApkRequest {
    pub apk_path: String,
    pub keystore: String,
    pub alias: String,
    /// Path to a file containing the store password, or a literal password.
    pub store_pass: String,
    pub key_pass: Option<String>,
    pub out_path: String,
}

#[derive(Debug, Serialize, JsonSchema)]
pub struct SimpleResult {
    pub ok: bool,
    pub detail: String,
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

fn adb_base(serial: &Option<String>) -> Vec<String> {
    match serial {
        Some(s) => vec!["-s".to_string(), s.clone()],
        None => Vec::new(),
    }
}

/// Latest run id for a workflow, or None if the repo has never run it.
async fn latest_run_id(repo: &str, workflow: &str) -> Option<String> {
    let out = run(
        "gh",
        &[
            "run".to_string(),
            "list".to_string(),
            "--repo".to_string(),
            repo.to_string(),
            "--workflow".to_string(),
            workflow.to_string(),
            "--limit".to_string(),
            "1".to_string(),
            "--json".to_string(),
            "databaseId".to_string(),
        ],
        None,
        60,
    )
    .await
    .ok()?;
    if out.code != 0 {
        return None;
    }
    let v: serde_json::Value = serde_json::from_str(out.stdout.trim()).ok()?;
    v.get(0)?
        .get("databaseId")?
        .as_u64()
        .map(|n| n.to_string())
}

/// Poll until a run newer than `baseline` shows up.
async fn wait_for_new_run(
    repo: &str,
    workflow: &str,
    baseline: Option<String>,
    timeout_secs: u64,
) -> Result<String, String> {
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(120.min(timeout_secs));
    loop {
        if let Some(id) = latest_run_id(repo, workflow).await {
            if Some(id.clone()) != baseline {
                return Ok(id);
            }
        }
        if std::time::Instant::now() > deadline {
            return Err(
                "timed out waiting for the dispatched workflow run to appear".to_string(),
            );
        }
        tokio::time::sleep(std::time::Duration::from_secs(4)).await;
    }
}

fn find_apk(dir: &Path) -> Option<PathBuf> {
    let mut stack = vec![dir.to_path_buf()];
    while let Some(d) = stack.pop() {
        let entries = match std::fs::read_dir(&d) {
            Ok(e) => e,
            Err(_) => continue,
        };
        for entry in entries.flatten() {
            let p = entry.path();
            if p.is_dir() {
                stack.push(p);
            } else if p.extension().map(|x| x == "apk").unwrap_or(false) {
                return Some(p);
            }
        }
    }
    None
}

fn artifact_dir(run_id: &str) -> PathBuf {
    std::env::temp_dir()
        .join("android-mcp")
        .join(format!("run-{run_id}"))
}

// ---------------------------------------------------------------------------
// Server
// ---------------------------------------------------------------------------

#[derive(Clone)]
pub struct AndroidServer {
    tool_router: ToolRouter<Self>,
}

#[tool_handler(router = self.tool_router)]
impl rmcp::ServerHandler for AndroidServer {}

#[tool_router(router = tool_router)]
impl AndroidServer {
    pub fn new() -> Self {
        Self {
            tool_router: Self::tool_router(),
        }
    }

    /// Build the app on GitHub Actions and return the downloaded APK.
    #[tool(
        name = "build_apk",
        description = "Dispatch the GitHub Actions Android build, wait for it, download the APK artifact and return its local path. Always use this instead of claiming a build passed."
    )]
    pub async fn build_apk(
        &self,
        params: Parameters<BuildApkRequest>,
    ) -> Result<Json<BuildApkResult>, String> {
        let p = params.0;
        let repo = p.repo.unwrap_or_else(|| env_or("HARNESS_REPO", ""));
        if repo.is_empty() {
            return Err("no repository: pass `repo` or set HARNESS_REPO".into());
        }
        let workflow = p
            .workflow
            .unwrap_or_else(|| env_or("HARNESS_WORKFLOW", DEFAULT_WORKFLOW));
        let task = p.task.unwrap_or_else(|| "assembleDebug".into());
        let git_ref = p.git_ref.unwrap_or_else(|| env_or("HARNESS_REF", "main"));
        let budget = p.timeout_secs.unwrap_or(1800);

        let baseline = latest_run_id(&repo, &workflow).await;

        let dispatch = run(
            "gh",
            &[
                "workflow".to_string(),
                "run".to_string(),
                workflow.clone(),
                "--repo".to_string(),
                repo.clone(),
                "--ref".to_string(),
                git_ref.clone(),
                "-f".to_string(),
                format!("task={task}"),
            ],
            None,
            120,
        )
        .await
        .map_err(|e| e.to_string())?;

        if dispatch.code != 0 {
            return Err(format!(
                "gh workflow run failed: {}",
                dispatch.stderr.trim()
            ));
        }

        let run_id = wait_for_new_run(&repo, &workflow, baseline, budget).await?;

        let watch = run(
            "gh",
            &[
                "run".to_string(),
                "watch".to_string(),
                run_id.clone(),
                "--repo".to_string(),
                repo.clone(),
                "--exit-status".to_string(),
            ],
            None,
            budget + 60,
        )
        .await
        .map_err(|e| e.to_string())?;

        if watch.code != 0 {
            let logs = run(
                "gh",
                &[
                    "run".to_string(),
                    "view".to_string(),
                    run_id.clone(),
                    "--repo".to_string(),
                    repo.clone(),
                    "--log-failed".to_string(),
                ],
                None,
                180,
            )
            .await
            .map(|o| o.stdout)
            .unwrap_or_default();
            return Err(format!(
                "build failed (run {run_id}). Failed-step log:\n{}",
                tail_lines(&logs, 200)
            ));
        }

        let dir = artifact_dir(&run_id);
        std::fs::create_dir_all(&dir).map_err(|e| format!("cannot create {}: {e}", dir.display()))?;

        let download = run(
            "gh",
            &[
                "run".to_string(),
                "download".to_string(),
                run_id.clone(),
                "--repo".to_string(),
                repo.clone(),
                "--dir".to_string(),
                dir.to_string_lossy().to_string(),
            ],
            None,
            300,
        )
        .await
        .map_err(|e| e.to_string())?;

        if download.code != 0 {
            return Err(format!("artifact download failed: {}", download.stderr.trim()));
        }

        let apk = find_apk(&dir)
            .ok_or_else(|| format!("build succeeded but no .apk was found under {}", dir.display()))?;

        Ok(Json(BuildApkResult {
            run_id,
            apk_path: apk.to_string_lossy().to_string(),
            artifact_dir: dir.to_string_lossy().to_string(),
            log_tail: tail_lines(&watch.stdout, 40),
        }))
    }

    /// Install an APK on the connected device or emulator.
    #[tool(
        name = "install_apk",
        description = "Install an APK on the attached device or emulator with adb install -r. Returns the package manager output."
    )]
    pub async fn install_apk(
        &self,
        params: Parameters<InstallApkRequest>,
    ) -> Result<Json<SimpleResult>, String> {
        let p = params.0;
        let mut args = adb_base(&p.serial);
        args.extend(["install".into(), "-r".into(), "-t".into(), p.apk_path.clone()]);

        let out = run("adb", &args, None, 300).await.map_err(|e| e.to_string())?;
        let ok = out.code == 0 && !out.stdout.contains("Failure");
        Ok(Json(SimpleResult {
            ok,
            detail: tail_lines(&format!("{}\n{}", out.stdout, out.stderr), 40),
        }))
    }

    /// Launch the app's launcher activity.
    #[tool(
        name = "launch_app",
        description = "Start the app's launcher activity on the device. Use after install_apk before taking a screenshot."
    )]
    pub async fn launch_app(
        &self,
        params: Parameters<LaunchAppRequest>,
    ) -> Result<Json<SimpleResult>, String> {
        let p = params.0;
        let mut args = adb_base(&p.serial);
        args.extend([
            "shell".into(),
            "monkey".into(),
            "-p".into(),
            p.package.clone(),
            "-c".into(),
            "android.intent.category.LAUNCHER".into(),
            "1".into(),
        ]);

        let out = run("adb", &args, None, 60).await.map_err(|e| e.to_string())?;
        Ok(Json(SimpleResult {
            ok: out.code == 0,
            detail: tail_lines(&out.stdout, 10),
        }))
    }

    /// Capture a PNG screenshot from the device.
    #[tool(
        name = "screenshot",
        description = "Capture the device screen as a PNG and return its path. Read the image before judging whether a UI change worked."
    )]
    pub async fn screenshot(
        &self,
        params: Parameters<ScreenshotRequest>,
    ) -> Result<Json<ScreenshotResult>, String> {
        let p = params.0;
        let mut args = adb_base(&p.serial);
        args.extend(["exec-out".into(), "screencap".into(), "-p".into()]);

        let bytes = run_bytes("adb", &args, 60).await.map_err(|e| e.to_string())?;
        let path = p.out_path.map(PathBuf::from).unwrap_or_else(|| {
            std::env::temp_dir().join(format!(
                "android-mcp-screen-{}.png",
                std::time::SystemTime::now()
                    .duration_since(std::time::UNIX_EPOCH)
                    .map(|d| d.as_millis())
                    .unwrap_or(0)
            ))
        });

        std::fs::write(&path, &bytes).map_err(|e| format!("cannot write {}: {e}", path.display()))?;

        Ok(Json(ScreenshotResult {
            png_path: path.to_string_lossy().to_string(),
            bytes: bytes.len(),
        }))
    }

    /// Dump logcat.
    #[tool(
        name = "logcat",
        description = "Dump the device logcat buffer. Call this when the app crashes or misbehaves; do not guess the error."
    )]
    pub async fn logcat(
        &self,
        params: Parameters<LogcatRequest>,
    ) -> Result<Json<SimpleResult>, String> {
        let p = params.0;
        let mut args = adb_base(&p.serial);
        args.push("logcat".into());
        if p.dump.unwrap_or(true) {
            args.push("-d".into());
        }
        args.push("-t".into());
        args.push(p.lines.unwrap_or(400).to_string());
        if let Some(tag) = p.tag {
            args.push("-s".into());
            args.push(tag);
        }

        let out = run("adb", &args, None, 90).await.map_err(|e| e.to_string())?;
        Ok(Json(SimpleResult {
            ok: out.code == 0,
            detail: tail_lines(&out.stdout, 400),
        }))
    }

    /// Sign an APK with apksigner.
    #[tool(
        name = "sign_apk",
        description = "Sign an APK with apksigner. Use only for release builds; the debug APK from build_apk is already installable."
    )]
    pub async fn sign_apk(
        &self,
        params: Parameters<SignApkRequest>,
    ) -> Result<Json<SimpleResult>, String> {
        let p = params.0;
        let key_pass = p.key_pass.unwrap_or_else(|| p.store_pass.clone());

        let args = vec![
            "sign".to_string(),
            "--ks".to_string(),
            p.keystore,
            "--ks-key-alias".to_string(),
            p.alias,
            "--ks-pass".to_string(),
            format!("pass:{}", p.store_pass),
            "--key-pass".to_string(),
            format!("pass:{key_pass}"),
            "--out".to_string(),
            p.out_path.clone(),
            p.apk_path,
        ];

        let out = run("apksigner", &args, None, 180).await.map_err(|e| e.to_string())?;
        Ok(Json(SimpleResult {
            ok: out.code == 0,
            detail: tail_lines(&format!("{}\n{}", out.stdout, out.stderr), 30),
        }))
    }
}

#[tokio::main]
async fn main() -> Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::from_default_env()
                .add_directive(tracing::Level::INFO.into()),
        )
        .with_writer(std::io::stderr)
        .with_ansi(false)
        .init();

    tracing::info!("android-mcp starting on stdio");

    let service = AndroidServer::new().serve(rmcp::transport::stdio()).await?;
    service.waiting().await?;
    Ok(())
}
