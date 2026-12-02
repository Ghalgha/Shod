use std::time::Duration;

pub(super) const DIAGNOSTIC_CLIENT_LIMIT: usize = 8;
pub(in crate::protocol) const DIAGNOSTIC_REQUEST_MAX_BYTES: usize = 128;
pub(super) const DIAGNOSTIC_HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(3);
pub(super) const DIAGNOSTIC_WRITE_TIMEOUT: Duration = Duration::from_secs(5);
pub(super) const DIAGNOSTIC_LEASE: Duration = Duration::from_secs(5 * 60);

pub(in crate::protocol) async fn read_diagnostic_request<R>(
    reader: &mut R,
) -> std::io::Result<Option<String>>
where
    R: tokio::io::AsyncRead + Unpin,
{
    use tokio::io::AsyncReadExt;

    let mut bytes = [0u8; DIAGNOSTIC_REQUEST_MAX_BYTES + 1];
    let mut length = 0usize;
    loop {
        let read = reader.read(&mut bytes[length..]).await?;
        if read == 0 {
            if length == 0 {
                return Ok(None);
            }
            break;
        }
        let end = length + read;
        if let Some(newline) = bytes[length..end].iter().position(|byte| *byte == b'\n') {
            length += newline;
            break;
        }
        length = end;
        if length == bytes.len() {
            return Err(std::io::Error::new(
                std::io::ErrorKind::InvalidData,
                "diagnostic request exceeds maximum length",
            ));
        }
    }
    let request = std::str::from_utf8(&bytes[..length]).map_err(|_| {
        std::io::Error::new(
            std::io::ErrorKind::InvalidData,
            "diagnostic request is not UTF-8",
        )
    })?;
    Ok(Some(request.trim().to_owned()))
}

pub(super) async fn write_diagnostic_line<W>(writer: &mut W, line: &str) -> bool
where
    W: tokio::io::AsyncWrite + Unpin,
{
    use tokio::io::AsyncWriteExt;

    matches!(
        tokio::time::timeout(DIAGNOSTIC_WRITE_TIMEOUT, async {
            writer.write_all(line.as_bytes()).await?;
            writer.write_all(b"\n").await
        })
        .await,
        Ok(Ok(()))
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::AsyncWriteExt;

    #[tokio::test]
    async fn diagnostic_request_reader_accepts_128_bytes_and_rejects_more() {
        let (mut writer, mut reader) = tokio::io::duplex(512);
        let expected = "x".repeat(DIAGNOSTIC_REQUEST_MAX_BYTES);
        writer
            .write_all(format!("{expected}\\n").as_bytes())
            .await
            .unwrap();
        assert_eq!(
            read_diagnostic_request(&mut reader).await.unwrap(),
            Some(expected)
        );

        let (mut writer, mut reader) = tokio::io::duplex(512);
        writer
            .write_all("x".repeat(DIAGNOSTIC_REQUEST_MAX_BYTES + 1).as_bytes())
            .await
            .unwrap();
        assert_eq!(
            read_diagnostic_request(&mut reader)
                .await
                .unwrap_err()
                .kind(),
            std::io::ErrorKind::InvalidData
        );
    }
}
