//! Handle registry for the JNI bridge.
//!
//! JNI handles are small positive integers, not raw pointers. The registry
//! owns an `Arc` per live receiver/encoder, so a call that races with
//! `destroy` keeps a valid object alive until it returns: there is no
//! use-after-free and no pointer that can be forged from Java.

use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard, OnceLock};

use crate::encoder::EncoderHandle;
use crate::receiver::Receiver;
use crate::ssdv::SsdvReceiver;

/// A native receiver handle can be the analog SSTV receiver or the digital
/// SSDV receiver. Both expose the same JNI/status/image surface.
pub enum ReceiverHandle {
    Sstv(Arc<Receiver>),
    Ssdv(Arc<SsdvReceiver>),
}

impl ReceiverHandle {
    pub fn shutdown(&self) {
        match self {
            Self::Sstv(receiver) => receiver.shutdown(),
            Self::Ssdv(receiver) => receiver.shutdown(),
        }
    }
}

struct Registry {
    next_id: i64,
    receivers: HashMap<i64, ReceiverHandle>,
    encoders: HashMap<i64, Arc<EncoderHandle>>,
}

static REGISTRY: OnceLock<Mutex<Registry>> = OnceLock::new();

fn map() -> &'static Mutex<Registry> {
    REGISTRY.get_or_init(|| {
        Mutex::new(Registry {
            next_id: 0,
            receivers: HashMap::new(),
            encoders: HashMap::new(),
        })
    })
}

fn guard() -> MutexGuard<'static, Registry> {
    map()
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn allocate_id(registry: &mut Registry) -> i64 {
    loop {
        registry.next_id = registry.next_id.wrapping_add(1);
        if registry.next_id > 0
            && !registry.receivers.contains_key(&registry.next_id)
            && !registry.encoders.contains_key(&registry.next_id)
        {
            return registry.next_id;
        }
    }
}

/// Store an analog SSTV receiver and return its handle.
pub fn insert_receiver(receiver: Receiver) -> i64 {
    let mut registry = guard();
    let id = allocate_id(&mut registry);
    registry
        .receivers
        .insert(id, ReceiverHandle::Sstv(Arc::new(receiver)));
    id
}

/// Store a digital SSDV receiver and return its handle.
pub fn insert_ssdv(receiver: SsdvReceiver) -> i64 {
    let mut registry = guard();
    let id = allocate_id(&mut registry);
    registry
        .receivers
        .insert(id, ReceiverHandle::Ssdv(Arc::new(receiver)));
    id
}

/// Look up a receiver. `None` for an unknown or destroyed handle.
pub fn get_receiver(handle: i64) -> Option<ReceiverHandle> {
    guard()
        .receivers
        .get(&handle)
        .map(|receiver| match receiver {
            ReceiverHandle::Sstv(receiver) => ReceiverHandle::Sstv(Arc::clone(receiver)),
            ReceiverHandle::Ssdv(receiver) => ReceiverHandle::Ssdv(Arc::clone(receiver)),
        })
}

/// Remove a receiver from the registry. `None` if the handle was unknown.
pub fn remove_receiver(handle: i64) -> Option<ReceiverHandle> {
    guard().receivers.remove(&handle)
}

/// Store an encoder handle and return its JNI id.
pub fn insert_encoder(encoder: EncoderHandle) -> i64 {
    let mut registry = guard();
    let id = allocate_id(&mut registry);
    registry.encoders.insert(id, Arc::new(encoder));
    id
}

/// Look up an encoder handle. `None` for an unknown or destroyed handle.
pub fn get_encoder(handle: i64) -> Option<Arc<EncoderHandle>> {
    guard().encoders.get(&handle).cloned()
}

/// Remove an encoder handle from the registry. `None` if the handle was
/// unknown. The caller is responsible for shutting the returned handle down.
pub fn remove_encoder(handle: i64) -> Option<Arc<EncoderHandle>> {
    guard().encoders.remove(&handle)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn receiver_handles_are_unique_and_removable() {
        let first = insert_receiver(Receiver::new(48_000, 0).expect("receiver"));
        let second = insert_receiver(Receiver::new(48_000, 0).expect("receiver"));
        assert_ne!(first, second);
        assert!(first > 0 && second > 0);
        assert!(get_receiver(first).is_some());
        assert!(remove_receiver(first).is_some());
        assert!(get_receiver(first).is_none());
        assert!(remove_receiver(first).is_none());
        assert!(get_receiver(second).is_some());
        assert!(remove_receiver(second).is_some());
        assert!(get_receiver(0).is_none());
        assert!(get_receiver(-1).is_none());
    }

    fn spawn_encoder() -> EncoderHandle {
        EncoderHandle::spawn(6, 320, 240, vec![0i32; 320 * 240], 48_000).expect("encoder")
    }

    #[test]
    fn encoder_handles_are_unique_and_removable() {
        let first = insert_encoder(spawn_encoder());
        let second = insert_encoder(spawn_encoder());
        assert_ne!(first, second);
        assert!(get_encoder(first).is_some());
        let removed = remove_encoder(first).expect("first handle");
        removed.shutdown();
        assert!(get_encoder(first).is_none());
        assert!(remove_encoder(first).is_none());
        let removed = remove_encoder(second).expect("second handle");
        removed.shutdown();
        assert!(get_encoder(second).is_none());
    }
}
