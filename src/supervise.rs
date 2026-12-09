//! Supervision of the server's periodic background loops.
//!
//! A bare `tokio::spawn(async { loop { .. } })` ends silently when one iteration
//! panics: the task is gone, nothing is logged and the work (push reminders,
//! media cleanup, trash purge, archive jobs) simply stops until the next
//! restart. [`spawn_supervised`] runs every iteration as its own task, logs and
//! reports a panic, and keeps the loop alive.

use std::future::Future;
use std::time::Duration;

use tokio::task::JoinHandle;

/// What a finished iteration asks for next.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Next {
    /// Sleep for the loop's interval.
    Wait,
    /// Run again at once (more work is due).
    Again,
}

/// Aborts the wrapped task when dropped, so cancelling the supervisor also
/// cancels the iteration it is waiting for.
struct AbortOnDrop(JoinHandle<Next>);

impl Drop for AbortOnDrop {
    fn drop(&mut self) {
        self.0.abort();
    }
}

/// Run `iteration` forever: after each one wait `interval`, unless it asked for
/// [`Next::Again`]. A panicking iteration is logged and reported to Sentry
/// (when configured) as `<name>.panicked`, then the loop continues after the
/// interval. Aborting the returned handle stops the loop and the running iteration.
pub fn spawn_supervised<F, Fut>(
    name: &'static str,
    interval: Duration,
    iteration: F,
) -> JoinHandle<()>
where
    F: Fn() -> Fut + Send + 'static,
    Fut: Future<Output = Next> + Send + 'static,
{
    tokio::spawn(async move {
        loop {
            let mut running = AbortOnDrop(tokio::spawn(iteration()));
            match (&mut running.0).await {
                Ok(Next::Again) => continue,
                Ok(Next::Wait) => {}
                Err(error) if error.is_panic() => report_panic(name),
                // Cancelled from outside (runtime shutdown): nothing left to supervise.
                Err(_) => return,
            }
            tokio::time::sleep(interval).await;
        }
    })
}

fn report_panic(name: &'static str) {
    // Only the loop name: panic payloads can carry request or user data.
    sentry::capture_message(&format!("{name}.panicked"), sentry::Level::Error);
    tracing::error!(worker = name, "worker.panicked");
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;
    use std::sync::atomic::{AtomicUsize, Ordering};

    use super::*;

    #[tokio::test]
    async fn loop_survives_a_panicking_iteration() {
        let runs = Arc::new(AtomicUsize::new(0));
        let counter = runs.clone();
        let handle = spawn_supervised("test", Duration::from_millis(5), move || {
            let counter = counter.clone();
            async move {
                if counter.fetch_add(1, Ordering::SeqCst) == 0 {
                    panic!("first iteration fails");
                }
                Next::Wait
            }
        });
        tokio::time::timeout(Duration::from_secs(5), async {
            while runs.load(Ordering::SeqCst) < 3 {
                tokio::time::sleep(Duration::from_millis(5)).await;
            }
        })
        .await
        .expect("the loop keeps running after the panic");
        assert!(!handle.is_finished());
        handle.abort();
    }

    #[tokio::test]
    async fn again_skips_the_interval() {
        let runs = Arc::new(AtomicUsize::new(0));
        let counter = runs.clone();
        let handle = spawn_supervised("test", Duration::from_secs(3600), move || {
            let counter = counter.clone();
            async move {
                if counter.fetch_add(1, Ordering::SeqCst) < 4 {
                    Next::Again
                } else {
                    Next::Wait
                }
            }
        });
        tokio::time::timeout(Duration::from_secs(5), async {
            while runs.load(Ordering::SeqCst) < 5 {
                tokio::time::sleep(Duration::from_millis(5)).await;
            }
        })
        .await
        .expect("follow-up runs do not wait for the interval");
        handle.abort();
    }
}
