//! android-harness — a small ACP client.
//!
//! It does not implement a model loop. It spawns an agent that already speaks
//! the Agent Client Protocol (Antigravity, Claude Code, Codex, OpenCode, ...),
//! hands it the `android-mcp` tool pack, sends one prompt, and streams the
//! session until the agent goes idle.
//!
//! Why ACP and not a hand-rolled tool loop: the labs tune their models against
//! their own harnesses, so reusing the official harness is the only way to get
//! full model quality *and* to use a subscription legitimately.

use anyhow::{anyhow, Result};
use serde_json::{json, Value};
use std::time::Duration;

mod rpc;
use rpc::RpcClient;

/// ACP protocol version this client speaks (schema v2).
const PROTOCOL_VERSION: u64 = 2;

struct Config {
    agent_program: String,
    agent_args: Vec<String>,
    cwd: String,
    prompt: String,
    mcp_binary: Option<String>,
    timeout_secs: u64,
}

fn print_help() {
    println!(
        r#"android-harness — drive any ACP coding agent with an Android tool pack

USAGE:
  harness --agent "<command>" --prompt "<task>" [options]

OPTIONS:
  --agent "<cmd>"   Agent command line, e.g. "antigravity-acp" or
                    "opencode acp". Falls back to $HARNESS_AGENT.
  --cwd <dir>       Repository to work in. Defaults to the current directory.
  --prompt <text>   The task for the agent.
  --mcp <path>      Absolute path to the android-mcp binary. Registers it as
                    a stdio MCP server for the session.
  --timeout <secs>  Give up and cancel after this long. Default 3600.
  -h, --help        Show this help.

EXAMPLE:
  harness \
    --agent "antigravity-acp" \
    --cwd ~/src/atelier \
    --mcp "$(pwd)/target/release/android-mcp" \
    --prompt "Add a settings screen. Build it, install it, screenshot it, and
              do not stop until the screenshot shows the new screen."
"#
    );
}

fn parse_args() -> Result<Config> {
    let mut agent: Option<String> = None;
    let mut cwd = std::env::current_dir()?.to_string_lossy().to_string();
    let mut prompt: Option<String> = None;
    let mut mcp_binary: Option<String> = None;
    let mut timeout_secs: u64 = 3600;

    let mut args = std::env::args().skip(1);
    while let Some(arg) = args.next() {
        match arg.as_str() {
            "--agent" => agent = args.next(),
            "--cwd" => {
                cwd = args
                    .next()
                    .ok_or_else(|| anyhow!("--cwd needs a value"))?
            }
            "--prompt" => prompt = args.next(),
            "--mcp" => mcp_binary = args.next(),
            "--timeout" => {
                timeout_secs = args
                    .next()
                    .ok_or_else(|| anyhow!("--timeout needs a value"))?
                    .parse()
                    .map_err(|_| anyhow!("--timeout must be a number of seconds"))?;
            }
            "-h" | "--help" => {
                print_help();
                std::process::exit(0);
            }
            other => return Err(anyhow!("unknown argument `{other}` (try --help)")),
        }
    }

    let agent = agent
        .or_else(|| std::env::var("HARNESS_AGENT").ok())
        .ok_or_else(|| anyhow!("no agent given: pass --agent \"<command>\" or set HARNESS_AGENT"))?;

    let mut parts = agent.split_whitespace();
    let agent_program = parts
        .next()
        .ok_or_else(|| anyhow!("--agent was empty"))?
        .to_string();
    let agent_args: Vec<String> = parts.map(str::to_string).collect();

    Ok(Config {
        agent_program,
        agent_args,
        cwd,
        prompt: prompt.ok_or_else(|| anyhow!("no task given: pass --prompt"))?,
        mcp_binary,
        timeout_secs,
    })
}

/// Flatten a content block tree into plain text.
fn extract_text(value: &Value) -> Option<String> {
    match value {
        Value::String(s) => Some(s.clone()),
        Value::Array(items) => {
            let parts: Vec<String> = items.iter().filter_map(extract_text).collect();
            if parts.is_empty() {
                None
            } else {
                Some(parts.join(""))
            }
        }
        Value::Object(map) => map
            .get("text")
            .and_then(|t| t.as_str())
            .map(|s| s.to_string()),
        _ => None,
    }
}

fn print_update(params: &Value) {
    let update = params.get("update").unwrap_or(params);
    let kind = update
        .get("sessionUpdate")
        .and_then(|v| v.as_str())
        .unwrap_or("update");

    match extract_text(update.get("content").unwrap_or(&Value::Null)) {
        Some(text) if !text.trim().is_empty() => println!("{text}"),
        _ => eprintln!("[{kind}]"),
    }
}

/// ACP v2 reports completion as a `state_update` going idle, not as the
/// `session/prompt` response. Walk the frame defensively because the state
/// envelope is versioned.
fn is_idle(value: &Value) -> bool {
    match value {
        Value::Object(map) => {
            if let Some(state) = map.get("state") {
                if state.as_str() == Some("idle") {
                    return true;
                }
                if state.get("state").and_then(|s| s.as_str()) == Some("idle") {
                    return true;
                }
            }
            map.values().any(is_idle)
        }
        Value::Array(items) => items.iter().any(is_idle),
        _ => false,
    }
}

/// Auto-approve with the narrowest available option.
fn permission_response(params: &Value) -> Value {
    let empty = Vec::new();
    let options = params
        .get("options")
        .and_then(|o| o.as_array())
        .unwrap_or(&empty);

    let pick = options
        .iter()
        .find(|o| o.get("kind").and_then(|k| k.as_str()) == Some("allow_once"))
        .or_else(|| {
            options
                .iter()
                .find(|o| o.get("kind").and_then(|k| k.as_str()) == Some("allow_always"))
        });

    match pick
        .and_then(|o| o.get("optionId"))
        .and_then(|v| v.as_str())
    {
        Some(option_id) => json!({ "outcome": { "outcome": "selected", "optionId": option_id } }),
        None => json!({ "outcome": { "outcome": "cancelled" } }),
    }
}

async fn run(cfg: Config) -> Result<()> {
    let (client, mut events) = RpcClient::spawn(&cfg.agent_program, &cfg.agent_args, &cfg.cwd)?;

    let init = client
        .request(
            "initialize",
            json!({
                "protocolVersion": PROTOCOL_VERSION,
                "info": { "name": "android-harness", "version": env!("CARGO_PKG_VERSION") },
                "capabilities": {}
            }),
        )
        .await?;

    let negotiated = init
        .get("protocolVersion")
        .and_then(|v| v.as_u64())
        .unwrap_or(0);
    if negotiated != PROTOCOL_VERSION {
        eprintln!(
            "[harness] agent negotiated protocol {negotiated}, client speaks {PROTOCOL_VERSION}"
        );
    }

    let mcp_servers = match &cfg.mcp_binary {
        Some(path) => json!([{
            "type": "stdio",
            "name": "android",
            "command": path,
            "args": [],
            "env": []
        }]),
        None => json!([]),
    };

    let session = client
        .request(
            "session/new",
            json!({ "cwd": cfg.cwd, "mcpServers": mcp_servers }),
        )
        .await?;

    let session_id = session
        .get("sessionId")
        .and_then(|v| v.as_str())
        .ok_or_else(|| anyhow!("agent did not return a sessionId"))?
        .to_string();

    eprintln!("[harness] session {session_id}");

    // v2 acknowledges insertion only; completion arrives as state updates.
    client
        .request(
            "session/prompt",
            json!({
                "sessionId": session_id,
                "prompt": [{ "type": "text", "text": cfg.prompt }]
            }),
        )
        .await?;

    let deadline = tokio::time::Instant::now() + Duration::from_secs(cfg.timeout_secs);

    loop {
        let remaining = deadline.saturating_duration_since(tokio::time::Instant::now());
        if remaining.is_zero() {
            eprintln!("[harness] out of time, cancelling the session");
            let _ = client
                .notify("session/cancel", json!({ "sessionId": session_id }))
                .await;
            break;
        }

        let frame = match tokio::time::timeout(remaining, events.recv()).await {
            Err(_) => {
                eprintln!("[harness] out of time, cancelling the session");
                let _ = client
                    .notify("session/cancel", json!({ "sessionId": session_id }))
                    .await;
                break;
            }
            Ok(None) => break,
            Ok(Some(frame)) => frame,
        };

        let method = frame
            .get("method")
            .and_then(|m| m.as_str())
            .unwrap_or("")
            .to_string();
        let id = frame.get("id").cloned();
        let params = frame.get("params").cloned().unwrap_or(Value::Null);

        match method.as_str() {
            "session/request_permission" => {
                let response = permission_response(&params);
                if let Some(id) = id {
                    client.respond(id, response).await?;
                }
            }
            "session/update" => {
                print_update(&params);
                if is_idle(&params) {
                    eprintln!("[harness] agent is idle");
                    break;
                }
            }
            other => {
                if let Some(id) = id {
                    client
                        .respond_error(
                            id,
                            -32601,
                            &format!("android-harness does not implement `{other}`"),
                        )
                        .await?;
                }
            }
        }
    }

    client.shutdown().await;
    Ok(())
}

#[tokio::main]
async fn main() -> Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(tracing_subscriber::EnvFilter::from_default_env())
        .with_writer(std::io::stderr)
        .with_ansi(false)
        .init();

    run(parse_args()?).await
}
