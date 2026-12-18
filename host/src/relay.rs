//! Perantara SOCKS5 lokal untuk akun tanpa VPN. WebView2 mengunci alamat proxy saat jendela dibuat, jadi
//! perantara inilah yang berpindah ke VPN, dan halamannya cukup dimuat ulang.

use std::io;
use tokio::{
    io::{copy_bidirectional, AsyncReadExt, AsyncWriteExt},
    net::{lookup_host, TcpListener, TcpStream},
    sync::watch,
    task::JoinHandle,
};

pub struct Relay {
    port: u16,
    /// `host:port` proxy SOCKS5 milik VPN. Kosong berarti internet biasa.
    upstream: watch::Sender<Option<String>>,
    server: JoinHandle<()>,
}

impl Relay {
    pub async fn start() -> io::Result<Self> {
        let listener = TcpListener::bind("127.0.0.1:0").await?;
        let port = listener.local_addr()?.port();
        let (upstream, mode) = watch::channel(None);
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

    /// Memindahkan jalur ke VPN dan memutus semua sambungan lama. Gagal bila VPN-nya bukan SOCKS5.
    pub fn use_vpn(&self, proxy: &str) -> bool {
        let Some(address) = proxy.strip_prefix("socks5://") else { return false };
        self.upstream.send_if_modified(|now| {
            let changed = now.as_deref() != Some(address);
            *now = Some(address.into());
            changed
        });
        true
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
    let mut server = match upstream {
        // Ujung sana juga SOCKS5, jadi isinya diteruskan apa adanya.
        Some(address) => TcpStream::connect(address).await?,
        None => direct(&mut client).await?,
    };
    copy_bidirectional(&mut client, &mut server).await.map(drop)
}

/// Menjawab permintaan CONNECT SOCKS5 lewat internet biasa.
async fn direct(client: &mut TcpStream) -> io::Result<TcpStream> {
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
    let port = client.read_u16().await?;
    let server = async {
        let mut addresses: Vec<_> = lookup_host((host, port)).await?.collect();
        // IPv6 yang rusak membuat tiap sambungan menunggu lama.
        addresses.sort_by_key(|a| a.is_ipv6());
        TcpStream::connect(&addresses[..]).await
    }
    .await;
    let code = if server.is_ok() { 0 } else { 5 };
    client.write_all(&[5, code, 0, 1, 0, 0, 0, 0, 0, 0]).await?;
    server
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn switching_to_vpn_cuts_direct_connections() {
        let site = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let vpn = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = site.local_addr().unwrap().port();
        let relay = Relay::start().await.unwrap();
        let connect = || TcpStream::connect(("127.0.0.1", relay.port));

        let mut browser = connect().await.unwrap();
        browser.write_all(&[5, 1, 0]).await.unwrap();
        let mut hello = [0; 2];
        browser.read_exact(&mut hello).await.unwrap();
        let mut ask = vec![5, 1, 0, 3, 9];
        ask.extend(b"127.0.0.1");
        ask.extend(port.to_be_bytes());
        browser.write_all(&ask).await.unwrap();
        let mut reply = [9; 10];
        browser.read_exact(&mut reply).await.unwrap();
        assert_eq!((hello, reply[1]), ([5, 0], 0));
        let (mut page, _) = site.accept().await.unwrap();
        page.write_all(b"halo").await.unwrap();
        let mut text = [0; 4];
        browser.read_exact(&mut text).await.unwrap();
        assert_eq!(&text, b"halo");

        assert!(!relay.use_vpn("http://127.0.0.1:1"));
        assert!(relay.use_vpn(&format!("socks5://{}", vpn.local_addr().unwrap())));
        assert!(matches!(browser.read(&mut text).await, Ok(0) | Err(_)), "sambungan lama harus putus");

        let mut browser = connect().await.unwrap();
        browser.write_all(b"lanj").await.unwrap();
        let (mut tunnel, _) = vpn.accept().await.unwrap();
        tunnel.read_exact(&mut text).await.unwrap();
        assert_eq!(&text, b"lanj");

        // VPN mati: ditolak, bukan kembali ke internet biasa.
        drop((vpn, tunnel));
        let mut browser = connect().await.unwrap();
        let _ = browser.write_all(&[5, 1, 0]).await;
        assert!(matches!(browser.read(&mut text).await, Ok(0) | Err(_)));
    }
}
