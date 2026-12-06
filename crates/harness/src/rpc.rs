//! Minimal JSON-RPC 2.0 client over a child process's stdio.
//!
//! ACP is JSON-RPC 2.0 with newline-delimited frames. We deliberately keep
//! payloads as `serde_json::Value` rather than generated structs: the protocol
//! is versioned and drifts, and a thin typed layer would break on every minor
//! bump. Callers build and read JSON directly.
//!
//! Two directions share the same pipe:
//!   - we send requests with an `id` and await the matching response
//!   - the agent sends *us* requests (`session/request_permission`) and
//!     notifications (`session/update`), which arrive on the returned channel

use anyhow::{anyhow, Result};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::process::Stdio;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::Arc;
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::process::{Child, ChildStdin, Command};
use tokio::sync::{mpsc, oneshot, Mutex};

type Pending = Arc<Mutex<HashMap<i64, oneshot::Sender<Result<Value, String>>>>>;

pub struct RpcClient {
    stdin: Mutex<ChildStdin>,
    next_id: AtomicI64,
    pending: Pending,
    child: Mutex<Child>,
}

impl RpcClient {
    /// Spawn `program` with `args` and start reading its stdout.
    pub fn spawn(
        program: &str,
        args: &[String],
        cwd: &str,
    ) -> Result<(Self, mpsc::UnboundedReceiver<Value>)> {
        let mut cmd = Command::new(program);
        cmd.args(args)
            .current_dir(cwd)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::inherit())
            .kill_on_drop(true);

        let mut child = cmd
            .spawn()
            .map_err(|e| anyhow!("could not start agent `{program}`: {e}"))?;

        let stdin = child
            .stdin
            .take()
            .ok_or_else(|| anyhow!("agent has no stdin"))?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| anyhow!("agent has no stdout"))?;

        let pending: Pending = Arc::new(Mutex::new(HashMap::new()));
        let (tx, rx) = mpsc::unbounded_channel();

        let reader_pending = pending.clone();
        tokio::spawn(async move {
            let mut lines = BufReader::new(stdout).lines();
            loop {
                let line = match lines.next_line().await {
                    Ok(Some(l)) => l,
                    _ => break,
                };
                let line = line.trim();
                if line.is_empty() {
                    continue;
                }
                let frame: Value = match serde_json::from_str(line) {
                    Ok(v) => v,
                    Err(_) => continue,
                };

                let id = frame.get("id").and_then(|i| i.as_i64());
                let has_method = frame.get("method").is_some();

                match (id, has_method) {
                    // Inbound request or notification from the agent.
                    (Some(_), true) | (None, true) => {
                        if tx.send(frame).is_err() {
                            break;
                        }
                    }
                    // Response to one of our requests.
                    (Some(id), false) => {
                        let sender = reader_pending.lock().await.remove(&id);
                        if let Some(sender) = sender {
                            let result = match frame.get("error") {
                                Some(err) => Err(err.to_string()),
                                None => Ok(frame.get("result").cloned().unwrap_or(Value::Null)),
                            };
                            let _ = sender.send(result);
                        }
                    }
                    _ => {}
                }
            }
        });

        Ok((
            Self {
                stdin: Mutex::new(stdin),
                next_id: AtomicI64::new(1),
                pending,
                child: Mutex::new(child),
            },
            rx,
        ))
    }

    pub async fn request(&self, method: &str, params: Value) -> Result<Value> {
        let id = self.next_id.fetch_add(1, Ordering::SeqCst);
        let (tx, rx) = oneshot::channel();
        self.pending.lock().await.insert(id, tx);

        self.write(&json!({
            "jsonrpc": "2.0",
            "id": id,
            "method": method,
            "params": params,
        }))
        .await?;

        match rx.await {
            Ok(Ok(v)) => Ok(v),
            Ok(Err(e)) => Err(anyhow!("agent rejected `{method}`: {e}")),
            Err(_) => Err(anyhow!("connection closed while awaiting `{method}`")),
        }
    }

    pub async fn notify(&self, method: &str, params: Value) -> Result<()> {
        self.write(&json!({
            "jsonrpc": "2.0",
            "method": method,
            "params": params,
        }))
        .await
    }

    pub async fn respond(&self, id: Value, result: Value) -> Result<()> {
        self.write(&json!({ "jsonrpc": "2.0", "id": id, "result": result }))
            .await
    }

    pub async fn respond_error(&self, id: Value, code: i64, message: &str) -> Result<()> {
        self.write(&json!({
            "jsonrpc": "2.0",
            "id": id,
            "error": { "code": code, "message": message },
        }))
        .await
    }

    pub async fn shutdown(&self) {
        self.child.lock().await.kill().await.ok();
    }

    async fn write(&self, frame: &Value) -> Result<()> {
        let mut line = serde_json::to_string(frame)?;
        line.push('\n');
        let mut guard = self.stdin.lock().await;
        guard.write_all(line.as_bytes()).await?;
        guard.flush().await?;
        Ok(())
    }
}
