use std::sync::{
    Arc,
    atomic::AtomicU64,
};
use tokio::sync::Mutex;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(super) enum PasswordEpochDecision {
    Current,
    Replaced,
}

pub struct PasswordEpochSlot {
    pub epoch: Arc<Mutex<PasswordEpochState>>,
    pub last_used_ms: AtomicU64,
}

impl PasswordEpochSlot {
    pub fn new(epoch: PasswordEpochState, now_ms: u64) -> Self {
        Self {
            epoch: Arc::new(Mutex::new(epoch)),
            last_used_ms: AtomicU64::new(now_ms),
        }
    }
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct PasswordEpochState {
    generation_id: u64,
    session_salt: String,
}

impl PasswordEpochState {
    pub fn new(generation_id: u64, session_salt: String) -> Self {
        Self {
            generation_id,
            session_salt,
        }
    }

    pub(super) fn admit(
        &mut self,
        generation_id: u64,
        session_salt: &str,
    ) -> PasswordEpochDecision {
        if generation_id != self.generation_id || session_salt != self.session_salt {
            self.generation_id = generation_id;
            self.session_salt = session_salt.to_owned();
            PasswordEpochDecision::Replaced
        } else {
            PasswordEpochDecision::Current
        }
    }

    pub(super) fn matches(&self, generation_id: u64, session_salt: &str) -> bool {
        self.generation_id == generation_id && self.session_salt == session_salt
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn active_password_session_replaces_any_different_key_without_ordering() {
        let mut state = PasswordEpochState::default();

        assert_eq!(state.admit(77, "salt-a"), PasswordEpochDecision::Replaced);
        assert_eq!(state.admit(77, "salt-a"), PasswordEpochDecision::Current);
        assert_eq!(state.admit(12, "salt-b"), PasswordEpochDecision::Replaced);
        assert_eq!(state.generation_id, 12);
        assert_eq!(state.session_salt, "salt-b");
        assert_eq!(state.admit(12, "salt-c"), PasswordEpochDecision::Replaced);
        assert_eq!(state.session_salt, "salt-c");
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 4)]
    async fn concurrent_session_admission_accepts_each_new_session_key() {
        let state = Arc::new(Mutex::new(PasswordEpochState::default()));
        let mut tasks = Vec::new();
        for generation in (1..=128u64).rev().chain(1..=128) {
            let state = state.clone();
            tasks.push(tokio::spawn(async move {
                let mut state = state.lock().await;
                state.admit(generation, &format!("salt-{generation}"))
            }));
        }
        for task in tasks {
            task.await.unwrap();
        }
        let mut state = state.lock().await;
        assert!(
            (1..=128).any(|generation| state.matches(generation, &format!("salt-{generation}")))
        );
        assert_eq!(
            state.admit(129, "salt-129"),
            PasswordEpochDecision::Replaced
        );
        assert_eq!(state.admit(129, "salt-129"), PasswordEpochDecision::Current);
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 4)]
    async fn ten_clients_concurrent_reconnections_keep_password_identities_isolated() {
        let states: Vec<_> = (0..10)
            .map(|_| Arc::new(Mutex::new(PasswordEpochState::default())))
            .collect();
        let mut tasks = Vec::new();

        for client in 0..10u64 {
            for generation in 1..=128u64 {
                let state = states[client as usize].clone();
                tasks.push(tokio::spawn(async move {
                    let salt = format!("client-{client}-generation-{generation}");
                    let mut state = state.lock().await;
                    state.admit(generation, &salt);
                }));
            }
        }
        for task in tasks {
            task.await.unwrap();
        }

        for (client, state) in states.iter().enumerate() {
            let state = state.lock().await;
            assert!(
                (1..=128).any(|generation| state.matches(
                    generation,
                    &format!("client-{client}-generation-{generation}")
                )),
                "client {client} retained another client's generation identity"
            );
        }
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 4)]
    async fn same_password_reconnections_converge_to_a_complete_generation_pair() {
        let state = Arc::new(Mutex::new(PasswordEpochState::default()));
        let mut tasks = Vec::new();
        for attempt in 0..1024u64 {
            let state = state.clone();
            tasks.push(tokio::spawn(async move {
                let generation = attempt.wrapping_mul(37).wrapping_add(11);
                let salt = format!("salt-{generation}-{attempt}");
                let mut state = state.lock().await;
                state.admit(generation, &salt);
            }));
        }
        for task in tasks {
            task.await.unwrap();
        }

        let state = state.lock().await;
        assert!(
            (0..1024u64).any(|attempt| {
                let generation = attempt.wrapping_mul(37).wrapping_add(11);
                state.matches(generation, &format!("salt-{generation}-{attempt}"))
            }),
            "generation and salt were observed from different reconnects"
        );
    }
}
