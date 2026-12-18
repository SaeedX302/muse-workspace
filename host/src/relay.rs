//! Perantara SOCKS5 lokal, satu per jendela Muse. WebView2 mengunci alamat proxy saat jendela dibuat, jadi
//! perantara inilah yang berganti jalur, dan halamannya cukup dimuat ulang.

use std::io;
use tokio::{
    io::{copy_bidirectional, AsyncReadExt, AsyncWriteExt},
    net::{lookup_host, TcpListener, TcpStream},
    sync::watch,
    task::JoinHandle,
};

pub struct Relay {
    port: u16,
    /// Alamat proxy VPN. `None` berarti internet biasa.
    upstream: watch::Sender<Option<String>>,
    server: JoinHandle<()>,
}

impl Relay {
    pub async fn start(vpn: Option<String>) -> io::Result<Self> {
        let listener = TcpListener::bind("127.0.0.1:0").await?;
        let port = listener.local_addr()?.port();
        let (upstream, mode) = watch::channel(vpn);
        let server = tokio::spawn(async move {
            loop {
                match listener.accept().await {
                    Ok((client, _)) => drop(tokio::spawn(serve(client, mode.clone()))),
                    // Misalnya saat kehabisan soket; jangan berputar tanpa jeda.
                    Err(_) => tokio::time::sleep(std::time::Duration::from_millis(100)).await,
                }
            }
        });
        Ok(Self { port, upstream, server })
    }

    pub fn proxy(&self) -> String {
        format!("socks5://127.0.0.1:{}", self.port)
    }

    /// Mengganti jalur dan memutus semua sambungan lama. Jalur yang sama dibiarkan.
    pub fn switch(&self, vpn: Option<String>) {
        self.upstream.send_if_modified(|now| {
            let changed = *now != vpn;
            *now = vpn;
            changed
        });
    }

    /// Menolak semua sambungan sampai jalur berikutnya siap.
    pub fn block(&self) {
        self.switch(Some(String::new()));
    }
}

impl Drop for Relay {
    fn drop(&mut self) {
        self.server.abort();
    }
}

async fn serve(client: TcpStream, mut mode: watch::Receiver<Option<String>>) {
    let upstream = mode.borrow_and_update().clone();
    tokio::select! {
        _ = forward(client, upstream) => {}
        // Jalur berganti atau jendelanya ditutup: sambungan lama tidak boleh tetap hidup.
        _ = mode.changed() => {}
    }
}

async fn forward(mut client: TcpStream, upstream: Option<String>) -> io::Result<()> {
    let mut server = match upstream.as_deref().map(|u| u.split_once("://")) {
        None => {
            let (host, port) = request(&mut client).await?;
            let server = direct(host, port).await;
            answer(&mut client, server).await?
        }
        // Ujung sana juga SOCKS5, jadi isinya diteruskan apa adanya.
        Some(Some(("socks5", address))) => TcpStream::connect(address).await?,
        Some(Some(("http", address))) => {
            let (host, port) = request(&mut client).await?;
            let server = through_http(address, &host, port).await;
            answer(&mut client, server).await?
        }
        Some(_) => return Err(io::ErrorKind::NotConnected.into()),
    };
    copy_bidirectional(&mut client, &mut server).await.map(drop)
}

/// Membaca permintaan CONNECT SOCKS5 dari browser.
async fn request(client: &mut TcpStream) -> io::Result<(String, u16)> {
    let refused = || io::Error::from(io::ErrorKind::InvalidData);
    if client.read_u8().await? != 5 {
        return Err(refused());
    }
    let mut methods = vec![0; client.read_u8().await?.into()];
    client.read_exact(&mut methods).await?;
    client.write_all(&[5, 0]).await?;
    let mut head = [0; 4];
    client.read_exact(&mut head).await?;
    if head[..2] != [5, 1] {
        return Err(refused());
    }
    let host = match head[3] {
        1 => std::net::Ipv4Addr::from(client.read_u32().await?).to_string(),
        3 => {
            let mut name = vec![0; client.read_u8().await?.into()];
            client.read_exact(&mut name).await?;
            String::from_utf8(name).map_err(|_| refused())?
        }
        4 => std::net::Ipv6Addr::from(client.read_u128().await?).to_string(),
        _ => return Err(refused()),
    };
    // Nama ini ikut ditulis di permintaan HTTP CONNECT.
    if !host.chars().all(|c| c.is_ascii_graphic()) {
        return Err(refused());
    }
    Ok((host, client.read_u16().await?))
}

async fn answer(client: &mut TcpStream, server: io::Result<TcpStream>) -> io::Result<TcpStream> {
    let code = if server.is_ok() { 0 } else { 5 };
    client.write_all(&[5, code, 0, 1, 0, 0, 0, 0, 0, 0]).await?;
    server
}

async fn direct(host: String, port: u16) -> io::Result<TcpStream> {
    let mut addresses: Vec<_> = lookup_host((host, port)).await?.collect();
    // IPv6 yang rusak membuat tiap sambungan menunggu lama.
    addresses.sort_by_key(|a| a.is_ipv6());
    TcpStream::connect(&addresses[..]).await
}

async fn through_http(proxy: &str, host: &str, port: u16) -> io::Result<TcpStream> {
    let mut server = TcpStream::connect(proxy).await?;
    let target = if host.contains(':') { format!("[{host}]:{port}") } else { format!("{host}:{port}") };
    server.write_all(format!("CONNECT {target} HTTP/1.1\r\nHost: {target}\r\n\r\n").as_bytes()).await?;
    let mut head = Vec::new();
    while !head.ends_with(b"\r\n\r\n") && head.len() < 8192 {
        head.push(server.read_u8().await?);
    }
    if head.starts_with(b"HTTP/1.") && head.get(8..12) == Some(b" 200") {
        Ok(server)
    } else {
        Err(io::ErrorKind::ConnectionRefused.into())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    async fn listen() -> (TcpListener, String) {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap().to_string();
        (listener, address)
    }

    /// Meminta sambungan seperti browser dan mengembalikan kode jawabannya.
    async fn browse(relay: &Relay, port: u16) -> (TcpStream, u8) {
        let mut browser = TcpStream::connect(("127.0.0.1", relay.port)).await.unwrap();
        let mut ask = vec![5, 1, 0, 5, 1, 0, 3, 9];
        ask.extend(b"127.0.0.1");
        ask.extend(port.to_be_bytes());
        browser.write_all(&ask).await.unwrap();
        let mut reply = [9; 12];
        let code = browser.read_exact(&mut reply).await.map_or(255, |_| reply[3]);
        (browser, code)
    }

    async fn closed(browser: &mut TcpStream) -> bool {
        matches!(browser.read(&mut [0; 4]).await, Ok(0) | Err(_))
    }

    #[tokio::test]
    async fn switching_cuts_old_connections_and_never_falls_back() {
        let (site, _) = listen().await;
        let (vpn, vpn_at) = listen().await;
        let port = site.local_addr().unwrap().port();
        let relay = Relay::start(None).await.unwrap();
        let (mut browser, code) = browse(&relay, port).await;
        assert_eq!(code, 0);
        let (mut page, _) = site.accept().await.unwrap();
        page.write_all(b"halo").await.unwrap();
        let mut text = [0; 4];
        browser.read_exact(&mut text).await.unwrap();
        assert_eq!(&text, b"halo");

        relay.switch(Some(format!("socks5://{vpn_at}")));
        assert!(closed(&mut browser).await, "sambungan lama harus putus");
        let mut browser = TcpStream::connect(("127.0.0.1", relay.port)).await.unwrap();
        browser.write_all(b"lanj").await.unwrap();
        let (mut tunnel, _) = vpn.accept().await.unwrap();
        tunnel.read_exact(&mut text).await.unwrap();
        assert_eq!(&text, b"lanj");

        // VPN mati atau belum siap: ditolak, bukan kembali ke internet biasa.
        drop((vpn, tunnel));
        assert_eq!(browse(&relay, port).await.1, 255);
        relay.block();
        assert_eq!(browse(&relay, port).await.1, 255);
        relay.switch(None);
        assert_eq!(browse(&relay, port).await.1, 0);
    }

    #[tokio::test]
    async fn http_proxy_gets_a_connect_request() {
        let (proxy, at) = listen().await;
        let relay = Relay::start(Some(format!("http://{at}"))).await.unwrap();
        for (status, code) in [("200 OK", 0), ("403 Forbidden", 5)] {
            let serve = async {
                let (mut s, _) = proxy.accept().await.unwrap();
                let mut head = vec![0; 1024];
                let n = s.read(&mut head).await.unwrap();
                assert!(head[..n].starts_with(b"CONNECT 127.0.0.1:443 HTTP/1.1\r\n"));
                s.write_all(format!("HTTP/1.1 {status}\r\n\r\n").as_bytes()).await.unwrap();
                s
            };
            let ((_, got), _s) = tokio::join!(browse(&relay, 443), serve);
            assert_eq!(got, code, "{status}");
        }
    }
}
