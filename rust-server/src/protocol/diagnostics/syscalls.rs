use super::super::metrics::SYSCALLS_CLIENTS;
use super::common::{
    DIAGNOSTIC_CLIENT_LIMIT, DIAGNOSTIC_HANDSHAKE_TIMEOUT, DIAGNOSTIC_LEASE,
    read_diagnostic_request, write_diagnostic_line,
};
use crate::App;
use anyhow::Result;
use std::sync::Arc;
use std::sync::atomic::Ordering;
use tokio::sync::Semaphore;

#[derive(Clone, Debug, serde::Serialize, serde::Deserialize)]
pub struct ThreadCpuFrame {
    pub tid: u32,
    pub name: String,
    pub user_cpu_ns: u64,
    pub system_cpu_ns: u64,
}

#[derive(Clone, Debug, serde::Serialize, serde::Deserialize)]
pub struct SyscallsFrame {
    pub timestamp_ms: u64,
    #[serde(default)]
    pub sample_window_ns: u64,
    #[serde(default)]
    pub process_cpu_ns: u64,
    #[serde(default)]
    pub process_user_cpu_ns: u64,
    #[serde(default)]
    pub process_system_cpu_ns: u64,
    #[serde(default)]
    pub dataplane_cpu_ns: u64,
    #[serde(default)]
    pub dataplane_tid: u32,
    #[serde(default)]
    pub threads: Vec<ThreadCpuFrame>,
    pub udp_rx_pps: u64,
    pub udp_rx_bps: u64,
    pub udp_rx_errors_s: u64,
    pub udp_tx_pps: u64,
    pub udp_tx_bps: u64,
    pub udp_tx_errors_s: u64,
    pub udp_tx_drops_s: u64,
    pub tun_rx_pps: u64,
    pub tun_rx_bps: u64,
    pub tun_rx_errors_s: u64,
    pub tun_tx_pps: u64,
    pub tun_tx_bps: u64,
    pub tun_tx_errors_s: u64,
    pub tun_tx_drops_s: u64,
    pub readiness_wakeups_s: u64,
    pub recv_syscalls_s: u64,
    pub send_syscalls_s: u64,
    pub rx_eagain_s: u64,
    pub tx_eagain_s: u64,
    pub crypto_ops_s: u64,
    pub active_sessions: u64,
    pub free_udp_tx_slots: u64,
    pub free_tun_tx_slots: u64,
    #[serde(default)]
    pub udp_rx_enobufs_s: u64,
    #[serde(default)]
    pub udp_tx_enobufs_s: u64,
    pub total_udp_rx_packets: u64,
    pub total_udp_tx_packets: u64,
    pub total_tun_rx_packets: u64,
    pub total_tun_tx_packets: u64,
}

pub static SYSCALLS_BROADCAST: std::sync::LazyLock<tokio::sync::broadcast::Sender<SyscallsFrame>> =
    std::sync::LazyLock::new(|| {
        let (tx, _) = tokio::sync::broadcast::channel(16);
        tx
    });

pub async fn run_syscalls_server(app: Arc<App>) -> Result<()> {
    let listener = tokio::net::TcpListener::bind("127.0.0.1:46004").await?;
    let clients = Arc::new(Semaphore::new(DIAGNOSTIC_CLIENT_LIMIT));
    loop {
        let Ok((socket, _)) = listener.accept().await else {
            continue;
        };
        let Ok(permit) = clients.clone().try_acquire_owned() else {
            continue;
        };
        let app = app.clone();
        tokio::spawn(async move {
            let _permit = permit;
            serve_syscalls_client(socket, app).await;
        });
    }
}

async fn serve_syscalls_client(socket: tokio::net::TcpStream, _app: Arc<App>) {
    let (mut reader, mut writer) = tokio::io::split(socket);
    let _request = match tokio::time::timeout(
        DIAGNOSTIC_HANDSHAKE_TIMEOUT,
        read_diagnostic_request(&mut reader),
    )
    .await
    {
        Ok(Ok(Some(request))) => request,
        _ => return,
    };
    if !cfg!(feature = "diagnostics") {
        return;
    }
    let _syscalls = SyscallsClient::new();
    let mut rx = SYSCALLS_BROADCAST.subscribe();
    let mut control = [0_u8; 64];
    let lease = tokio::time::sleep(DIAGNOSTIC_LEASE);
    tokio::pin!(lease);
    loop {
        tokio::select! {
            received = tokio::io::AsyncReadExt::read(&mut reader, &mut control) => {
                match received {
                    Ok(0) | Err(_) => break,
                    Ok(_) => lease.as_mut().reset(tokio::time::Instant::now() + DIAGNOSTIC_LEASE),
                }
            }
            _ = &mut lease => break,
            frame = rx.recv() => match frame {
                Ok(frame) => {
                    if let Ok(json) = serde_json::to_string(&frame)
                        && !write_diagnostic_line(&mut writer, &json).await
                    {
                        break;
                    }
                }
                Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => {}
                Err(tokio::sync::broadcast::error::RecvError::Closed) => break,
            }
        }
    }
}

struct SyscallsClient;

impl SyscallsClient {
    fn new() -> Self {
        SYSCALLS_CLIENTS.fetch_add(1, Ordering::AcqRel);
        Self
    }
}

impl Drop for SyscallsClient {
    fn drop(&mut self) {
        SYSCALLS_CLIENTS.fetch_sub(1, Ordering::AcqRel);
    }
}
