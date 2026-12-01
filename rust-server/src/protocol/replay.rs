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
