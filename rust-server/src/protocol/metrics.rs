use crate::tokio_io::IoCounters;
use std::sync::{
    RwLock,
    atomic::{AtomicU64, Ordering},
};

pub fn epoch_snapshot_len() -> usize {
    ENGINE_EPOCHS_GAUGE.load(Ordering::Relaxed) as usize
}

pub static GLOBAL_IO_COUNTERS: std::sync::LazyLock<RwLock<IoCounters>> =
    std::sync::LazyLock::new(|| RwLock::new(IoCounters::default()));

#[allow(dead_code)]
pub static CRYPTO_OPS_COUNTER: AtomicU64 = AtomicU64::new(0);
pub static ACTIVE_SESSIONS_GAUGE: AtomicU64 = AtomicU64::new(0);
pub static HOT_SESSION_CAPACITY_GAUGE: AtomicU64 = AtomicU64::new(0);
pub static ENGINE_EPOCHS_GAUGE: AtomicU64 = AtomicU64::new(0);
pub static STREAM_REPAIRS_GAUGE: AtomicU64 = AtomicU64::new(0);
pub static STREAM_INVENTORY_GAUGE: AtomicU64 = AtomicU64::new(0);
pub static SYSCALLS_CLIENTS: AtomicU64 = AtomicU64::new(0);

#[inline(always)]
pub(super) fn record_crypto_op(enabled: bool) {
    #[cfg(feature = "diagnostics")]
    {
        if enabled {
            CRYPTO_OPS_COUNTER.fetch_add(1, Ordering::Relaxed);
        }
    }
    #[cfg(not(feature = "diagnostics"))]
    {
        let _ = enabled;
    }
}
