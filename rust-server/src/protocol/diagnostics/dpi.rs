use super::super::PANEL_RESTART_NOTICE;
use super::common::{
    DIAGNOSTIC_CLIENT_LIMIT, DIAGNOSTIC_HANDSHAKE_TIMEOUT, DIAGNOSTIC_LEASE,
    read_diagnostic_request, write_diagnostic_line,
};
use anyhow::Result;
use std::{
    collections::VecDeque,
    sync::{Arc, RwLock},
    time::{SystemTime, UNIX_EPOCH},
};
use tokio::sync::Semaphore;

#[derive(Clone, Debug, serde::Serialize, serde::Deserialize)]
pub struct DpiFrame {
    pub timestamp_ms: u64,
    pub direction: String,
    pub src: String,
    pub dst: String,
    pub proto: String,
    pub pt: u8,
    pub seq: u64,
    pub len: usize,
    pub wire_len: usize,
    pub password: String,
    pub gen_id: u64,
    pub salt: String,
    pub detail: String,
    pub hex_preview: String,
}

pub static DPI_RING: std::sync::LazyLock<RwLock<VecDeque<DpiFrame>>> =
    std::sync::LazyLock::new(|| RwLock::new(VecDeque::with_capacity(100)));

pub static DPI_BROADCAST: std::sync::LazyLock<tokio::sync::broadcast::Sender<DpiFrame>> =
    std::sync::LazyLock::new(|| {
        let (tx, _) = tokio::sync::broadcast::channel(64);
        tx
    });

pub fn record_dpi(frame: DpiFrame) {
    if let Ok(mut ring) = DPI_RING.try_write() {
        if ring.len() >= 100 {
            ring.pop_front();
        }
        ring.push_back(frame.clone());
    }
    let _ = DPI_BROADCAST.send(frame);
}

pub fn dpi_ring_len() -> usize {
    DPI_RING.read().map(|ring| ring.len()).unwrap_or(0)
}

pub fn hex_and_ascii_dump(data: &[u8]) -> String {
    let limit = data.len().min(64);
    let mut out = String::with_capacity(limit * 4);
    for chunk in data.get(..limit).unwrap_or_default().chunks(16) {
        for byte in chunk {
            use std::fmt::Write;
            let _ = write!(out, "{byte:02x} ");
        }
        if chunk.len() < 16 {
            for _ in 0..16 - chunk.len() {
                out.push_str("   ");
            }
        }
        out.push_str(" | ");
        for byte in chunk {
            if (32..=126).contains(byte) {
                out.push(*byte as char);
            } else {
                out.push('.');
            }
        }
        out.push('\n');
    }
    if data.len() > limit {
        use std::fmt::Write;
        let _ = writeln!(out, "... (+{} more bytes)", data.len() - limit);
    }
    out
}

#[inline(always)]
fn is_dpi_control(plain: &[u8]) -> bool {
    plain.starts_with(b"GETCONF:")
        || plain.starts_with(b"TUNCONF:")
        || plain.starts_with(b"ROUTING:")
        || plain.starts_with(b"WORKERS:")
        || plain.starts_with(b"GETWORKERS:")
        || plain.starts_with(b"TUNWORKERS:")
        || plain == PANEL_RESTART_NOTICE
        || plain.starts_with(b"DENIED:")
        || plain.starts_with(b"DISCONNECT:")
        || (plain.len() >= 5 && matches!(plain.first(), Some(20..=22)))
}

#[inline(always)]
#[cfg(feature = "diagnostics")]
pub(in crate::protocol) fn should_record_dpi(
    enabled: bool,
    now_ms: u64,
    payload_counter: &mut u64,
    last_sample_ms: &mut u64,
    plain: &[u8],
) -> bool {
    if !enabled {
        return false;
    }
    if !is_dpi_control(plain) {
        *payload_counter = payload_counter.wrapping_add(1);
        if *payload_counter & 511 != 0 {
            return false;
        }
    }
    if now_ms.saturating_sub(*last_sample_ms) < 200 {
        return false;
    }
    *last_sample_ms = now_ms;
    true
}

#[inline(always)]
#[cfg(not(feature = "diagnostics"))]
pub(in crate::protocol) fn should_record_dpi(
    enabled: bool,
    now_ms: u64,
    payload_counter: &mut u64,
    last_sample_ms: &mut u64,
    plain: &[u8],
) -> bool {
    let _ = (enabled, now_ms, payload_counter, last_sample_ms, plain);
    false
}

fn display_control_payload(plain: &[u8]) -> String {
    let text = String::from_utf8_lossy(plain);
    let Some(payload) = text.strip_prefix("GETCONF:") else {
        return text.into_owned();
    };
    let parts = payload.split('|').collect::<Vec<_>>();
    if parts.len() < 3 {
        return "GETCONF:[REDACTED]".to_owned();
    }
    let first = parts[0];
    let rest = parts[2..].join("|");
    if rest.is_empty() {
        format!("GETCONF:{first}|[REDACTED]")
    } else {
        format!("GETCONF:{first}|[REDACTED]|{rest}")
    }
}

#[allow(clippy::too_many_arguments)]
pub fn record_packet_dpi(
    direction: &'static str,
    src: &str,
    dst: &str,
    pt: u8,
    seq: u64,
    plain: &[u8],
    wire_len: usize,
    password: &str,
    gen_id: u64,
    salt: &str,
) {
    let control = is_dpi_control(plain);
    let proto = match pt {
        111 => "RTP-OBFS Audio (PT=111)",
        96 => "RTP-OBFS Video (PT=96)",
        _ => "RTP-OBFS (Custom)",
    };
    let detail = if [
        b"GETCONF:".as_slice(),
        b"TUNCONF:".as_slice(),
        b"ROUTING:".as_slice(),
        b"WORKERS:".as_slice(),
        b"GETWORKERS:".as_slice(),
        b"TUNWORKERS:".as_slice(),
        b"DENIED:".as_slice(),
        b"DISCONNECT:".as_slice(),
    ]
    .iter()
    .any(|prefix| plain.starts_with(prefix))
    {
        display_control_payload(plain)
    } else if plain.iter().all(|byte| *byte == 0xff) {
        format!("KeepAlive Ping ({} bytes)", plain.len())
    } else {
        format!("Payload ({} bytes)", plain.len())
    };
    let timestamp_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64;
    let hex_preview = if control {
        hex_and_ascii_dump(detail.as_bytes())
    } else {
        String::new()
    };
    record_dpi(DpiFrame {
        timestamp_ms,
        direction: direction.to_owned(),
        src: src.to_owned(),
        dst: dst.to_owned(),
        proto: proto.to_owned(),
        pt,
        seq,
        len: plain.len(),
        wire_len,
        password: password.to_owned(),
        gen_id,
        salt: salt.to_owned(),
        detail,
        hex_preview,
    });
}

pub async fn run_dpi_server() -> Result<()> {
    if !cfg!(feature = "diagnostics") {
        return Ok(());
    }
    let listener = tokio::net::TcpListener::bind("127.0.0.1:46003").await?;
    let clients = Arc::new(Semaphore::new(DIAGNOSTIC_CLIENT_LIMIT));
    loop {
        let Ok((socket, _)) = listener.accept().await else {
            continue;
        };
        let Ok(permit) = clients.clone().try_acquire_owned() else {
            continue;
        };
        tokio::spawn(async move {
            let _permit = permit;
            serve_dpi_client(socket).await;
        });
    }
}

async fn serve_dpi_client(socket: tokio::net::TcpStream) {
    let (mut reader, mut writer) = tokio::io::split(socket);
    let request = match tokio::time::timeout(
        DIAGNOSTIC_HANDSHAKE_TIMEOUT,
        read_diagnostic_request(&mut reader),
    )
    .await
    {
        Ok(Ok(Some(request))) => request,
        _ => return,
    };
    let requested = if request.starts_with("GET_DPI:") {
        request
            .strip_prefix("GET_DPI:")
            .unwrap_or("0")
            .parse::<usize>()
            .unwrap_or(0)
    } else {
        0
    };
    let samples = if requested > 0 {
        if let Ok(ring) = DPI_RING.try_read() {
            let count = requested.min(ring.len());
            ring.iter()
                .skip(ring.len() - count)
                .cloned()
                .collect::<Vec<_>>()
        } else {
            Vec::new()
        }
    } else {
        Vec::new()
    };
    for frame in samples {
        if let Ok(json) = serde_json::to_string(&frame)
            && !write_diagnostic_line(&mut writer, &json).await
        {
            return;
        }
    }
    if requested > 0 {
        return;
    }
    let mut rx = DPI_BROADCAST.subscribe();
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
    drop(rx);
    if DPI_BROADCAST.receiver_count() == 0
        && let Ok(mut ring) = DPI_RING.write()
    {
        ring.clear();
        ring.shrink_to_fit();
    }
}
