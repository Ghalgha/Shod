use super::MAX_STREAM_WORKERS;

pub(super) const STREAM_REPAIR_PREFIX: &[u8] = b"\xffShod_STREAM_REPAIR_V1";
const STREAM_ALIVE_PREFIX: &[u8] = b"\xffShod_STREAM_ALIVE_V1";
const STREAM_REPAIR_GRACE_MS: u64 = 30_000;
const STREAM_REPAIR_ESCALATE_MS: u64 = 60_000;
const STREAM_ALIVE_INTERVAL_MS: u64 = 10_000;
const STREAM_ALIVE_REPEAT: u8 = 2;
pub(super) const STREAM_CONTROL_CARRIERS: usize = 3;

#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub(super) struct StreamIdentity {
    pub(super) password: String,
    pub(super) generation_id: u64,
    pub(super) session_salt: String,
}

pub(super) struct StreamInventory {
    pub(super) desired_count: u16,
    desired_session_id: u64,
    present: [bool; MAX_STREAM_WORKERS + 1],
    pub(super) carriers: Vec<usize>,
    pub(super) seen: bool,
}

impl StreamInventory {
    pub(super) fn new() -> Self {
        Self {
            desired_count: 0,
            desired_session_id: 0,
            present: [false; MAX_STREAM_WORKERS + 1],
            carriers: Vec::with_capacity(STREAM_CONTROL_CARRIERS),
            seen: false,
        }
    }

    pub(super) fn reset(&mut self) {
        self.desired_count = 0;
        self.desired_session_id = 0;
        self.present.fill(false);
        self.carriers.clear();
        self.seen = false;
    }

    pub(super) fn observe(
        &mut self,
        slot: usize,
        session_id: u64,
        desired_count: u16,
        worker_id: usize,
    ) {
        if session_id >= self.desired_session_id {
            self.desired_count = desired_count;
            self.desired_session_id = session_id;
        }
        self.present[worker_id] = true;
        self.seen = true;
        if self.carriers.len() < STREAM_CONTROL_CARRIERS {
            self.carriers.push(slot);
        }
    }

    pub(super) fn fill_missing(&self, out: &mut Vec<u16>) {
        let desired = usize::from(self.desired_count).min(MAX_STREAM_WORKERS);
        for worker in 1..=desired {
            if !self.present[worker] {
                out.push(worker as u16);
            }
        }
    }
}

#[derive(Default)]
pub(super) struct StreamRepairRound {
    pub(super) sequence: u64,
    last_missing: Vec<u16>,
    first_missing_ms: u64,
    last_sent_ms: u64,
    alive_ids: Vec<u16>,
    alive_desired_count: u16,
    alive_sent_ms: u64,
    alive_sent: u8,
    pub(super) last_seen_ms: u64,
}

impl StreamRepairRound {
    pub(super) fn repair_payload(
        &mut self,
        missing: &[u16],
        desired_count: u16,
        now_ms: u64,
    ) -> Option<Vec<u8>> {
        if missing != self.last_missing.as_slice() {
            self.sequence = self.sequence.wrapping_add(1).max(1);
            self.last_missing.clear();
            self.last_missing.extend_from_slice(missing);
            self.first_missing_ms = now_ms;
            self.last_sent_ms = 0;
            self.alive_ids.clear();
            self.alive_sent = 0;
        }
        if now_ms.saturating_sub(self.first_missing_ms) < STREAM_REPAIR_GRACE_MS {
            return None;
        }
        if self.last_sent_ms != 0
            && now_ms.saturating_sub(self.last_sent_ms) < STREAM_REPAIR_ESCALATE_MS
        {
            return None;
        }
        if self.last_sent_ms != 0 {
            self.sequence = self.sequence.wrapping_add(1).max(1);
        }
        self.last_sent_ms = now_ms;
        Some(stream_control_payload(
            STREAM_REPAIR_PREFIX,
            self.sequence,
            desired_count,
            &self.last_missing,
        ))
    }

    pub(super) fn recovered(&mut self, desired_count: u16, now_ms: u64) {
        if self.last_missing.is_empty() {
            return;
        }
        self.alive_ids = std::mem::take(&mut self.last_missing);
        self.alive_desired_count = desired_count;
        self.alive_sent_ms = 0;
        self.alive_sent = 0;
        self.first_missing_ms = now_ms;
        self.last_sent_ms = 0;
    }

    pub(super) fn alive_payload(&mut self, now_ms: u64) -> Option<Vec<u8>> {
        if self.alive_ids.is_empty()
            || self.alive_sent >= STREAM_ALIVE_REPEAT
            || (self.alive_sent_ms != 0
                && now_ms.saturating_sub(self.alive_sent_ms) < STREAM_ALIVE_INTERVAL_MS)
        {
            return None;
        }
        self.alive_sent = self.alive_sent.saturating_add(1);
        self.alive_sent_ms = now_ms;
        Some(stream_control_payload(
            STREAM_ALIVE_PREFIX,
            self.sequence,
            self.alive_desired_count,
            &self.alive_ids,
        ))
    }

    pub(super) fn active(&self) -> bool {
        !self.last_missing.is_empty()
            || (!self.alive_ids.is_empty() && self.alive_sent < STREAM_ALIVE_REPEAT)
    }
}

fn stream_control_payload(
    prefix: &[u8],
    sequence: u64,
    desired_count: u16,
    worker_ids: &[u16],
) -> Vec<u8> {
    let count = worker_ids.len().min(u8::MAX as usize);
    let mut payload = Vec::with_capacity(prefix.len() + 11 + count * 2);
    payload.extend_from_slice(prefix);
    payload.extend_from_slice(&sequence.to_be_bytes());
    payload.extend_from_slice(&desired_count.to_be_bytes());
    payload.push(count as u8);
    for worker_id in worker_ids.iter().take(count) {
        payload.extend_from_slice(&worker_id.to_be_bytes());
    }
    payload
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
        fn stream_control_payload_is_compact_and_deterministic() {
            let payload = stream_control_payload(STREAM_REPAIR_PREFIX, 7, 36, &[14, 28]);
            assert!(payload.starts_with(STREAM_REPAIR_PREFIX));
            let offset = STREAM_REPAIR_PREFIX.len();
            assert_eq!(&payload[offset..offset + 8], &7u64.to_be_bytes());
            assert_eq!(&payload[offset + 8..offset + 10], &36u16.to_be_bytes());
            assert_eq!(payload[offset + 10], 2);
            assert_eq!(&payload[offset + 11..offset + 13], &14u16.to_be_bytes());
            assert_eq!(&payload[offset + 13..offset + 15], &28u16.to_be_bytes());
            assert_eq!(payload.len(), STREAM_REPAIR_PREFIX.len() + 15);
        }

    #[test]
        fn stream_repair_round_deduplicates_and_escalates_by_sequence() {
            let mut round = StreamRepairRound::default();
            assert!(round.repair_payload(&[14, 28], 36, 0).is_none());
            let first = round.repair_payload(&[14, 28], 36, 30_000).unwrap();
            assert!(round.repair_payload(&[14, 28], 36, 31_000).is_none());
            let next = round.repair_payload(&[14, 28], 36, 90_000).unwrap();
            assert_ne!(first, next);
        }

    #[test]
        fn stream_repair_round_emits_alive_after_recovery() {
            let mut round = StreamRepairRound::default();
            assert!(round.repair_payload(&[14], 36, 0).is_none());
            let repair = round.repair_payload(&[14], 36, 30_000).unwrap();
            round.recovered(36, 30_100);
            let alive = round.alive_payload(30_100).unwrap();
            assert!(alive.starts_with(STREAM_ALIVE_PREFIX));
            assert_ne!(repair, alive);
            assert!(round.alive_payload(35_500).is_none());
            assert!(round.alive_payload(40_100).is_some());
            assert!(round.alive_payload(45_100).is_none());
        }

    #[test]
        fn ten_stream_repair_rounds_converge_without_cross_client_state() {
            let mut rounds: Vec<_> = (0..10).map(|_| StreamRepairRound::default()).collect();
            for (client, round) in rounds.iter_mut().enumerate() {
                let missing = [client as u16 + 1, client as u16 + 21];
                assert!(round.repair_payload(&missing, 36, 0).is_none());
                let repair = round
                    .repair_payload(&missing, 36, STREAM_REPAIR_GRACE_MS)
                    .unwrap();
                assert!(repair.ends_with(&(client as u16 + 21).to_be_bytes()));
                round.recovered(36, STREAM_REPAIR_GRACE_MS + 1);
                let alive = round.alive_payload(STREAM_REPAIR_GRACE_MS + 1).unwrap();
                assert!(alive.starts_with(STREAM_ALIVE_PREFIX));
            }
        }

    #[test]
        fn stream_control_payload_represents_all_supported_workers() {
            let workers: Vec<u16> = (1..=MAX_STREAM_WORKERS_U16).collect();
            let payload =
                stream_control_payload(STREAM_REPAIR_PREFIX, 9, MAX_STREAM_WORKERS_U16, &workers);
            let offset = STREAM_REPAIR_PREFIX.len();
            assert_eq!(payload[offset + 10], MAX_STREAM_WORKERS_U16 as u8);
            assert_eq!(
                &payload[payload.len() - 2..],
                &MAX_STREAM_WORKERS_U16.to_be_bytes()
            );
        }

    #[test]
        fn stream_control_payload_caps_untrusted_worker_list_at_u8_limit() {
            let workers: Vec<u16> = (0..300u16).collect();
            let payload = stream_control_payload(STREAM_REPAIR_PREFIX, 4, 300, &workers);
            let offset = STREAM_REPAIR_PREFIX.len();
            assert_eq!(payload[offset + 10], u8::MAX);
            assert_eq!(
                payload.len(),
                STREAM_REPAIR_PREFIX.len() + 11 + usize::from(u8::MAX) * 2
            );
        }
}
