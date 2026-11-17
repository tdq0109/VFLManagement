#Requires -RunAsAdministrator
# Mo cong 1883 (MQTT) cho mang LAN 192.168.1.0/24.
# Mo PowerShell bang "Run as Administrator", cd vao thu muc face-bridge roi chay:
#   powershell -ExecutionPolicy Bypass -File .\scripts\open-firewall.ps1
# Go bo:
#   powershell -ExecutionPolicy Bypass -File .\scripts\open-firewall.ps1 -Remove

param([switch]$Remove, [string]$Subnet = "192.168.1.0/24", [int]$Port = 1883)

$ErrorActionPreference = 'Stop'
$name   = "FaceBridge-MQTT-$Port"
# VMCreatorId cua WSL (Docker Desktop dung WSL2, che do networkingMode=mirrored)
$wslId  = '{40E0AC32-46A5-438A-A0B2-2B479E8F2E90}'

if ($Remove) {
    Remove-NetFirewallRule -Name $name -ErrorAction SilentlyContinue
    Remove-NetFirewallHyperVRule -Name "$name-WSL" -ErrorAction SilentlyContinue
    "Da go rule $name"
    return
}

try {
    # 1) Windows Defender Firewall (ap dung ca profile Public vi Wi-Fi dang de Public)
    Remove-NetFirewallRule -Name $name -ErrorAction SilentlyContinue
    New-NetFirewallRule -Name $name -DisplayName "Face bridge MQTT $Port (LAN)" `
        -Direction Inbound -Protocol TCP -LocalPort $Port -RemoteAddress $Subnet `
        -Action Allow -Profile Any | Out-Null

    # 2) Hyper-V firewall cho WSL (bat buoc khi networkingMode=mirrored).
    #    Tren Windows 11 moi, rule o buoc 1 tu dong duoc ap sang Hyper-V firewall
    #    (VMCreatorId=Any, PolicyStoreSourceType=HostFirewallLocal) -> chi tao rieng neu chua co.
    Start-Sleep -Seconds 1
    $inherited = Get-NetFirewallHyperVRule -Name $name -ErrorAction SilentlyContinue
    if ($inherited) {
        "Hyper-V firewall: da ke thua rule tu Windows Firewall (VMCreatorId=$($inherited.VMCreatorId))"
    } else {
        Remove-NetFirewallHyperVRule -Name "$name-WSL" -ErrorAction SilentlyContinue
        New-NetFirewallHyperVRule -Name "$name-WSL" -DisplayName "Face bridge MQTT $Port (WSL)" `
            -Direction Inbound -VMCreatorId $wslId -Protocol TCP -LocalPorts $Port `
            -RemoteAddresses $Subnet -Action Allow | Out-Null
    }
}
catch {
    Write-Host "LOI: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}

Get-NetFirewallRule -Name $name | Select-Object Name, Enabled, Action, Profile | Format-Table -AutoSize
Get-NetFirewallHyperVRule | Where-Object { $_.Name -like "$name*" } | Select-Object Name, Enabled, Action, LocalPorts, RemoteAddresses | Format-Table -AutoSize
Write-Host "OK - cong $Port da mo cho $Subnet" -ForegroundColor Green
