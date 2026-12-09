//! Client address resolution behind a reverse proxy.
//!
//! Rate limits and audit entries key on the client address. Behind a proxy on
//! the same host every connection comes from the proxy, so the TCP peer alone
//! would put all users into one bucket. `TRUSTED_PROXIES` lists the peers whose
//! `X-Forwarded-For` / `X-Real-IP` headers are believed; for any other peer the
//! headers are ignored (they are client controlled).

use std::net::{IpAddr, Ipv6Addr, SocketAddr};
use std::sync::Arc;

use axum::Router;
use axum::extract::{ConnectInfo, Request, State};
use axum::http::HeaderMap;
use axum::middleware::{self, Next};
use axum::response::Response;

/// A set of proxy addresses and networks whose forwarding headers are trusted.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct TrustedProxies {
    networks: Vec<(IpAddr, u8)>,
}

/// `TRUSTED_PROXIES` is not a comma-separated list of IPs, CIDRs or `loopback`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ParseError;

impl std::fmt::Display for ParseError {
    fn fmt(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        formatter.write_str(
            "TRUSTED_PROXIES must be a comma-separated list of IP addresses, CIDR ranges or loopback",
        )
    }
}

impl std::error::Error for ParseError {}

impl TrustedProxies {
    /// Parse a comma-separated list of addresses (`10.0.0.1`), networks
    /// (`10.0.0.0/8`) and the shorthand `loopback` (127.0.0.0/8 and ::1).
    /// An empty value trusts nobody.
    pub fn parse(value: &str) -> Result<Self, ParseError> {
        let mut networks = Vec::new();
        for entry in value
            .split(',')
            .map(str::trim)
            .filter(|entry| !entry.is_empty())
        {
            if entry.eq_ignore_ascii_case("loopback") {
                networks.push((IpAddr::from([127, 0, 0, 0]), 8));
                networks.push((IpAddr::from(Ipv6Addr::LOCALHOST), 128));
                continue;
            }
            let (address, prefix) = match entry.split_once('/') {
                Some((address, prefix)) => (
                    address.trim(),
                    Some(prefix.trim().parse::<u8>().map_err(|_| ParseError)?),
                ),
                None => (entry, None),
            };
            let address = address
                .trim_start_matches('[')
                .trim_end_matches(']')
                .parse::<IpAddr>()
                .map_err(|_| ParseError)?
                .to_canonical();
            let max = if address.is_ipv4() { 32 } else { 128 };
            let prefix = prefix.unwrap_or(max);
            if prefix > max {
                return Err(ParseError);
            }
            networks.push((address, prefix));
        }
        Ok(Self { networks })
    }

    pub fn is_empty(&self) -> bool {
        self.networks.is_empty()
    }

    /// Whether `address` is one of the trusted proxies.
    pub fn contains(&self, address: IpAddr) -> bool {
        let address = address.to_canonical();
        self.networks
            .iter()
            .any(|(network, prefix)| in_network(address, *network, *prefix))
    }
}

fn in_network(address: IpAddr, network: IpAddr, prefix: u8) -> bool {
    match (address, network) {
        (IpAddr::V4(address), IpAddr::V4(network)) => {
            masked(u128::from(u32::from(address)), prefix + 96)
                == masked(u128::from(u32::from(network)), prefix + 96)
        }
        (IpAddr::V6(address), IpAddr::V6(network)) => {
            masked(u128::from(address), prefix) == masked(u128::from(network), prefix)
        }
        _ => false,
    }
}

/// Keep the first `prefix` bits of a 128-bit address.
fn masked(value: u128, prefix: u8) -> u128 {
    match prefix {
        0 => 0,
        1..=127 => value & (!0u128 << (128 - u32::from(prefix))),
        _ => value,
    }
}

/// The address a request came from.
///
/// Without a trusted peer this is the TCP peer. When the peer is a trusted
/// proxy it is the rightmost `X-Forwarded-For` entry that is not itself a
/// trusted proxy (everything to its left is client controlled), else
/// `X-Real-IP`, else the peer.
pub fn client_ip(peer: IpAddr, headers: &HeaderMap, proxies: &TrustedProxies) -> IpAddr {
    let peer = peer.to_canonical();
    if !proxies.contains(peer) {
        return peer;
    }
    let forwarded = headers
        .get_all("x-forwarded-for")
        .iter()
        .filter_map(|value| value.to_str().ok())
        .flat_map(|value| value.split(','))
        .map(str::trim)
        .filter(|entry| !entry.is_empty())
        .collect::<Vec<_>>();
    if !forwarded.is_empty() {
        let mut leftmost = None;
        for entry in forwarded.iter().rev() {
            let Some(address) = parse_forwarded(entry) else {
                // A garbled entry cannot be attributed; do not look further left.
                return peer;
            };
            if !proxies.contains(address) {
                return address;
            }
            leftmost = Some(address);
        }
        // Every hop is a trusted proxy: the chain started inside the trusted network.
        return leftmost.unwrap_or(peer);
    }
    headers
        .get("x-real-ip")
        .and_then(|value| value.to_str().ok())
        .and_then(|value| parse_forwarded(value.trim()))
        .unwrap_or(peer)
}

/// An address as proxies write it: plain, `[v6]`, `v4:port` or `[v6]:port`.
fn parse_forwarded(entry: &str) -> Option<IpAddr> {
    if let Ok(address) = entry.parse::<IpAddr>() {
        return Some(address.to_canonical());
    }
    if let Ok(socket) = entry.parse::<SocketAddr>() {
        return Some(socket.ip().to_canonical());
    }
    entry
        .strip_prefix('[')
        .and_then(|rest| rest.strip_suffix(']'))
        .and_then(|inner| inner.parse::<IpAddr>().ok())
        .map(|address| address.to_canonical())
}

/// Replace the connection's peer address with the resolved client address, so every
/// handler that keys limits or audit entries on `ConnectInfo` sees the real client.
async fn resolve_peer(
    State(proxies): State<Arc<TrustedProxies>>,
    mut request: Request,
    next: Next,
) -> Response {
    let peer = request
        .extensions()
        .get::<ConnectInfo<SocketAddr>>()
        .map(|ConnectInfo(address)| *address);
    if let Some(peer) = peer {
        let resolved = client_ip(peer.ip(), request.headers(), &proxies);
        if resolved != peer.ip() {
            request
                .extensions_mut()
                .insert(ConnectInfo(SocketAddr::new(resolved, peer.port())));
        }
    }
    next.run(request).await
}

/// Resolve the client address behind trusted proxies. A no-op when none are configured.
pub fn with_trusted_proxies(router: Router, proxies: TrustedProxies) -> Router {
    if proxies.is_empty() {
        return router;
    }
    router.layer(middleware::from_fn_with_state(
        Arc::new(proxies),
        resolve_peer,
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn proxies(value: &str) -> TrustedProxies {
        TrustedProxies::parse(value).unwrap()
    }

    fn headers(pairs: &[(&'static str, &str)]) -> HeaderMap {
        let mut map = HeaderMap::new();
        for (name, value) in pairs {
            map.append(*name, value.parse().unwrap());
        }
        map
    }

    fn ip(value: &str) -> IpAddr {
        value.parse().unwrap()
    }

    #[test]
    fn parses_addresses_networks_and_loopback() {
        assert!(proxies("").is_empty());
        let trusted = proxies("loopback, 10.0.0.0/8, 2001:db8::/32, 192.0.2.7");
        for address in ["127.0.0.1", "::1", "10.9.8.7", "2001:db8::5", "192.0.2.7"] {
            assert!(trusted.contains(ip(address)), "{address}");
        }
        for address in ["11.0.0.1", "2001:db9::1", "192.0.2.8", "128.0.0.1"] {
            assert!(!trusted.contains(ip(address)), "{address}");
        }
        assert!(proxies("::ffff:127.0.0.1").contains(ip("127.0.0.1")));
        assert!(proxies("127.0.0.1").contains(ip("::ffff:127.0.0.1")));
        assert!(proxies("0.0.0.0/0").contains(ip("203.0.113.9")));
        for bad in ["nope", "10.0.0.0/33", "::1/129", "10.0.0.1/x", "10.0.0.1;"] {
            assert!(TrustedProxies::parse(bad).is_err(), "{bad}");
        }
    }

    #[test]
    fn untrusted_peer_cannot_spoof_headers() {
        let spoofed = headers(&[
            ("x-forwarded-for", "198.51.100.1"),
            ("x-real-ip", "198.51.100.2"),
        ]);
        assert_eq!(
            client_ip(ip("203.0.113.9"), &spoofed, &proxies("loopback")),
            ip("203.0.113.9")
        );
        assert_eq!(
            client_ip(ip("127.0.0.1"), &spoofed, &TrustedProxies::default()),
            ip("127.0.0.1")
        );
    }

    #[test]
    fn trusted_peer_uses_rightmost_untrusted_forwarded_address() {
        let trusted = proxies("loopback, 10.0.0.0/8");
        // The client prepended a fake address; the proxy appended the real one.
        let chain = headers(&[("x-forwarded-for", "1.1.1.1, 203.0.113.9, 10.0.0.2")]);
        assert_eq!(
            client_ip(ip("127.0.0.1"), &chain, &trusted),
            ip("203.0.113.9")
        );
        // Several header lines count as one chain.
        let lines = headers(&[
            ("x-forwarded-for", "1.1.1.1"),
            ("x-forwarded-for", "203.0.113.9"),
        ]);
        assert_eq!(
            client_ip(ip("127.0.0.1"), &lines, &trusted),
            ip("203.0.113.9")
        );
        // Only trusted hops: the leftmost one.
        let internal = headers(&[("x-forwarded-for", "10.0.0.5, 10.0.0.2")]);
        assert_eq!(
            client_ip(ip("127.0.0.1"), &internal, &trusted),
            ip("10.0.0.5")
        );
    }

    #[test]
    fn handles_ipv6_ports_and_garbage() {
        let trusted = proxies("loopback");
        let v6 = headers(&[("x-forwarded-for", "2001:db8::42")]);
        assert_eq!(client_ip(ip("::1"), &v6, &trusted), ip("2001:db8::42"));
        let bracketed = headers(&[("x-forwarded-for", "[2001:db8::42]:443, 203.0.113.9:5555")]);
        assert_eq!(
            client_ip(ip("::1"), &bracketed, &trusted),
            ip("203.0.113.9")
        );
        let mapped = headers(&[("x-forwarded-for", "::ffff:203.0.113.9")]);
        assert_eq!(client_ip(ip("::1"), &mapped, &trusted), ip("203.0.113.9"));
        // An unparseable rightmost entry falls back to the peer.
        let garbage = headers(&[("x-forwarded-for", "1.1.1.1, not-an-ip")]);
        assert_eq!(
            client_ip(ip("127.0.0.1"), &garbage, &trusted),
            ip("127.0.0.1")
        );
    }

    #[test]
    fn falls_back_to_real_ip_then_peer() {
        let trusted = proxies("loopback");
        let real = headers(&[("x-real-ip", "203.0.113.9")]);
        assert_eq!(
            client_ip(ip("127.0.0.1"), &real, &trusted),
            ip("203.0.113.9")
        );
        let bad = headers(&[("x-real-ip", "nope")]);
        assert_eq!(client_ip(ip("127.0.0.1"), &bad, &trusted), ip("127.0.0.1"));
        assert_eq!(
            client_ip(ip("127.0.0.1"), &HeaderMap::new(), &trusted),
            ip("127.0.0.1")
        );
    }
}
