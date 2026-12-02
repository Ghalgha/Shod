pub struct ReplayState {
    initialized: bool,
    highest: u16,
    bitmap: Option<Box<[u64; 256]>>,
}

const REPLAY_WINDOW_BITS: usize = 16_384;
const REPLAY_WORD_BITS: usize = 64;

impl ReplayState {
    pub(crate) fn new() -> Self {
        Self {
            initialized: false,
            highest: 0,
            bitmap: None,
        }
    }

    pub(super) fn accept(&mut self, seq: u16) -> bool {
        self.bitmap.get_or_insert_with(|| Box::new([0; 256]));
        if !self.initialized {
            self.initialized = true;
            self.highest = seq;
            self.set_srtp_bit(seq);
            return true;
        }
        let forward = seq.wrapping_sub(self.highest);
        if forward != 0 && forward < 32768 {
            if forward as usize >= REPLAY_WINDOW_BITS {
                if let Some(bitmap) = self.bitmap.as_mut() {
                    bitmap.fill(0);
                }
            } else {
                self.clear_advanced(self.highest.wrapping_add(1), forward as usize);
            }
            self.highest = seq;
            self.set_srtp_bit(seq);
            return true;
        }
        let behind = self.highest.wrapping_sub(seq);
        if behind as usize >= REPLAY_WINDOW_BITS || self.test_srtp_bit(seq) {
            return false;
        }
        self.set_srtp_bit(seq);
        true
    }

    fn set_srtp_bit(&mut self, counter: u16) {
        let index = usize::from(counter) % REPLAY_WINDOW_BITS;
        if let Some(bitmap) = self.bitmap.as_mut() {
            bitmap[index / REPLAY_WORD_BITS] |= 1 << (index % REPLAY_WORD_BITS);
        }
    }

    fn clear_advanced(&mut self, first: u16, count: usize) {
        let mut bit = usize::from(first) % REPLAY_WINDOW_BITS;
        let mut remaining = count;
        if let Some(bitmap) = self.bitmap.as_mut() {
            while remaining != 0 {
                let offset = bit % REPLAY_WORD_BITS;
                let width = remaining.min(REPLAY_WORD_BITS - offset);
                let mask = if width == REPLAY_WORD_BITS {
                    u64::MAX
                } else {
                    ((1u64 << width) - 1) << offset
                };
                bitmap[bit / REPLAY_WORD_BITS] &= !mask;
                bit = (bit + width) % REPLAY_WINDOW_BITS;
                remaining -= width;
            }
        }
    }

    fn test_srtp_bit(&self, counter: u16) -> bool {
        let index = usize::from(counter) % REPLAY_WINDOW_BITS;
        self.bitmap.as_ref().is_some_and(|bitmap| {
            bitmap[index / REPLAY_WORD_BITS] & (1 << (index % REPLAY_WORD_BITS)) != 0
        })
    }
}

#[cfg(test)]
mod tests {
    use super::ReplayState;
    use rand::{rngs::SmallRng, Rng, SeedableRng};
    use std::collections::HashSet;

    #[test]
    fn replay_window_handles_u16_wrap_and_duplicates() {
        let mut replay = ReplayState::new();
        assert!(replay.accept(65_534));
        assert!(replay.accept(65_535));
        assert!(replay.accept(0));
        assert!(replay.accept(1));
        assert!(!replay.accept(1));
        assert!(!replay.accept(65_535));
    }

    #[test]
    fn replay_window_enforces_exact_window_and_half_range_boundaries() {
        let mut replay = ReplayState::new();
        assert!(replay.accept(100));
        assert!(replay.accept(16_483));
        assert!(!replay.accept(100));
        assert!(!replay.accept(99));
        assert!(replay.accept(101));
        assert!(!replay.accept(101));

        let mut replay = ReplayState::new();
        assert!(replay.accept(100));
        assert!(replay.accept(16_484));
        assert!(!replay.accept(100));

        let mut replay = ReplayState::new();
        assert!(replay.accept(0));
        assert!(replay.accept(32_767));

        let mut replay = ReplayState::new();
        assert!(replay.accept(0));
        assert!(!replay.accept(32_768));
    }

    #[test]
    fn ten_clients_one_gigabit_replay_path_is_predictable() {
        use std::sync::atomic::{AtomicU64, Ordering};

        const CLIENTS: usize = 10;
        const PACKET_BYTES: u64 = 1_250;
        const PACKETS_PER_CLIENT: u16 = 10_000;
        let admitted_bytes = AtomicU64::new(0);

        std::thread::scope(|scope| {
            for client in 0..CLIENTS {
                let admitted_bytes = &admitted_bytes;
                scope.spawn(move || {
                    let mut replay = ReplayState::new();
                    for sequence in 0..PACKETS_PER_CLIENT {
                        assert!(
                            replay.accept(sequence),
                            "client {client}, sequence {sequence}"
                        );
                        admitted_bytes.fetch_add(PACKET_BYTES, Ordering::Relaxed);
                    }
                });
            }
        });

        assert_eq!(
            admitted_bytes.load(Ordering::Relaxed),
            u64::try_from(CLIENTS).unwrap() * u64::from(PACKETS_PER_CLIENT) * PACKET_BYTES
        );
    }

    #[test]
    fn replay_window_accepts_one_hundred_thousand_packets_through_wraps() {
        let mut replay = ReplayState::new();
        for sequence in 0..100_000u32 {
            assert!(replay.accept(sequence as u16), "sequence {sequence}");
        }
    }

    #[test]
    fn replay_window_rejects_deterministic_duplicates_and_stale_packets() {
        let mut replay = ReplayState::new();
        for sequence in 0..20_000u32 {
            assert!(replay.accept(sequence as u16));
            assert!(!replay.accept(sequence as u16));
        }
        assert!(!replay.accept(0));
        assert!(!replay.accept(1));
    }

    #[test]
    fn replay_window_accepts_initial_sequence_in_upper_half() {
        for start_seq in [32768u16, 40000, 49151, 65535] {
            let mut replay = ReplayState::new();
            for offset in 0..1000u16 {
                let seq = start_seq.wrapping_add(offset);
                assert!(replay.accept(seq), "start {start_seq}, seq {seq}");
            }
        }
    }

    struct ReplayReference {
        initialized: bool,
        highest_seq: u16,
        highest_ext: i64,
        seen: HashSet<i64>,
    }

    impl ReplayReference {
        fn new() -> Self {
            Self {
                initialized: false,
                highest_seq: 0,
                highest_ext: 0,
                seen: HashSet::new(),
            }
        }

        fn accept(&mut self, seq: u16) -> bool {
            const WINDOW: i64 = 16_384;

            if !self.initialized {
                self.initialized = true;
                self.highest_seq = seq;
                self.highest_ext = i64::from(seq);
                self.seen.insert(self.highest_ext);
                return true;
            }

            let forward = seq.wrapping_sub(self.highest_seq);
            if forward != 0 && forward < 32_768 {
                let next = self.highest_ext + i64::from(forward);

                if i64::from(forward) >= WINDOW {
                    self.seen.clear();
                } else {
                    for counter in (self.highest_ext + 1)..=next {
                        self.seen.remove(&(counter - WINDOW));
                    }
                }

                self.highest_seq = seq;
                self.highest_ext = next;
                self.seen.insert(next);
                return true;
            }

            let behind = self.highest_seq.wrapping_sub(seq);
            if i64::from(behind) >= WINDOW {
                return false;
            }

            self.seen
                .insert(self.highest_ext - i64::from(behind))
        }
    }

    #[test]
    fn replay_window_reuses_bitmap_slots_without_accepting_stale_sequences() {
        let mut replay = ReplayState::new();

        assert!(replay.accept(7));
        assert!(replay.accept(16_391));
        assert!(!replay.accept(7));
        assert!(!replay.accept(16_391));
        assert!(replay.accept(8));
    }

    #[test]
    fn replay_window_matches_independent_reference_model() {
        for case in 0..32u64 {
            let mut rng = SmallRng::seed_from_u64(0x5EED_2026 ^ case);
            let mut actual = ReplayState::new();
            let mut reference = ReplayReference::new();
            let mut history = Vec::with_capacity(4096);

            for step in 0..4096 {
                let seq = if !reference.initialized {
                    rng.gen_range(0..=u16::MAX)
                } else {
                    match rng.gen_range(0..100) {
                        0..=49 => reference
                            .highest_seq
                            .wrapping_add(rng.gen_range(1..=32767)),
                        50..=69 => reference
                            .highest_seq
                            .wrapping_sub(rng.gen_range(0..=16383)),
                        70..=79 => reference
                            .highest_seq
                            .wrapping_sub(rng.gen_range(16384..=32768)),
                        80..=89 => history[rng.gen_range(0..history.len())],
                        _ => rng.gen_range(0..=u16::MAX),
                    }
                };

                assert_eq!(
                    actual.accept(seq),
                    reference.accept(seq),
                    "case={case}, step={step}, seq={seq}"
                );

                history.push(seq);
            }
        }
    }
}

