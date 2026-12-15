# Menampilkan notifikasi Windows. Teks datang lewat variabel lingkungan, jadi tidak pernah dibaca sebagai perintah.
$ErrorActionPreference = 'Stop'
$app = 'io.github.ncholis.muse-workspace'
$key = "HKCU:\Software\Classes\AppUserModelId\$app"
if (-not (Test-Path $key)) {
    New-Item $key -Force | Out-Null
    New-ItemProperty $key -Name DisplayName -Value 'muse-workspace' | Out-Null
}
[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null
[Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom, ContentType = WindowsRuntime] | Out-Null
$xml = New-Object Windows.Data.Xml.Dom.XmlDocument
$xml.LoadXml('<toast activationType="protocol"><visual><binding template="ToastGeneric"><text/><text/></binding></visual></toast>')
$xml.DocumentElement.SetAttribute('launch', $env:MW_URL)
$lines = $xml.GetElementsByTagName('text')
$lines.Item(0).AppendChild($xml.CreateTextNode($env:MW_TITLE)) | Out-Null
$lines.Item(1).AppendChild($xml.CreateTextNode($env:MW_BODY)) | Out-Null
$toast = New-Object Windows.UI.Notifications.ToastNotification $xml
[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($app).Show($toast)
