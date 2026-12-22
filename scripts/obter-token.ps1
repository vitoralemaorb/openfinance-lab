# Obtém um access token do auth-server pelo fluxo authorization code + PKCE.
# Uso: powershell -ExecutionPolicy Bypass -File scripts\obter-token.ps1 [-Scope "openid accounts"] [-ShowClaims]
param(
    [string] $Scope = 'openid accounts balances',
    [switch] $ShowClaims
)

$ErrorActionPreference = 'Stop'

# Precisam ser iguais aos do application.yaml do auth-server.
$authServer = 'http://localhost:9000'
$clientId = 'finance-hub'
$redirectUri = 'http://127.0.0.1:8090/authorized'

function Exit-WithError([string] $Message) {
    Write-Host "Erro: $Message" -ForegroundColor Red
    exit 1
}

# Base64 que pode ir na URL: troca + e / por - e _ e tira o = do final.
function ConvertTo-Base64Url([byte[]] $Bytes) {
    [Convert]::ToBase64String($Bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

# 32 bytes de um gerador criptográfico (o Get-Random do PowerShell 5.1 é previsível).
function New-RandomValue {
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    $generator.GetBytes($bytes)
    ConvertTo-Base64Url $bytes
}

# code_challenge = BASE64URL(SHA256(code_verifier))
function Get-CodeChallenge([string] $Verifier) {
    $sha256 = [Security.Cryptography.SHA256]::Create()
    ConvertTo-Base64Url $sha256.ComputeHash([Text.Encoding]::ASCII.GetBytes($Verifier))
}

function Get-ClientSecret {
    $envFile = Join-Path $PSScriptRoot '..\.env'
    if (-not (Test-Path $envFile)) {
        Exit-WithError 'arquivo .env não encontrado na raiz do projeto. Crie a partir do .env.example.'
    }
    $line = Get-Content $envFile -Encoding UTF8 |
        Where-Object { $_ -match '^\s*FINANCE_HUB_CLIENT_SECRET\s*=' } |
        Select-Object -Last 1
    if (-not $line) {
        Exit-WithError 'FINANCE_HUB_CLIENT_SECRET não está no .env.'
    }
    ($line -split '=', 2)[1].TrimStart()
}

# Lê o miolo do JWT. Só decodifica: não confere a assinatura (isso é papel do banco).
function Get-JwtClaims([string] $Token) {
    $payload = $Token.Split('.')[1].Replace('-', '+').Replace('_', '/')
    $payload = $payload.PadRight([int]([Math]::Ceiling($payload.Length / 4) * 4), '=')
    [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($payload)) | ConvertFrom-Json
}

# 1. Segredo do client
$clientSecret = Get-ClientSecret

# 2. PKCE e state
$codeVerifier = New-RandomValue
$codeChallenge = Get-CodeChallenge $codeVerifier
$state = New-RandomValue

# 3. Autorização no navegador
$authorizeUrl = "$authServer/oauth2/authorize?response_type=code" +
    "&client_id=$clientId" +
    "&redirect_uri=$([Uri]::EscapeDataString($redirectUri))" +
    "&scope=$([Uri]::EscapeDataString($Scope))" +
    "&state=$state" +
    "&code_challenge=$codeChallenge" +
    '&code_challenge_method=S256'

Write-Host 'Abrindo o navegador. Entre como ana e autorize os escopos.'
Write-Host 'No final, o navegador mostra um erro de conexão: é esperado, nada roda na porta 8090 ainda.'
Start-Process $authorizeUrl

# 4. Code: aceita a URL inteira ou só o code
$answer = (Read-Host 'Cole a URL da barra de endereço (ou só o code)').Trim()
if ($answer -match '^https?://') {
    Add-Type -AssemblyName System.Web
    $query = [Web.HttpUtility]::ParseQueryString(([Uri] $answer).Query)
    if ($query['error']) {
        Exit-WithError "autorização recusada: $($query['error']) $($query['error_description'])"
    }
    if ($query['state'] -cne $state) {
        Exit-WithError 'o state não confere: essa URL não é a resposta deste pedido.'
    }
    $code = $query['code']
} else {
    $code = $answer
}
if (-not $code) {
    Exit-WithError 'nenhum code informado.'
}

# 5. Troca do code pelo token (client_secret_basic: id e segredo vão no cabeçalho)
$credentials = [Uri]::EscapeDataString($clientId) + ':' + [Uri]::EscapeDataString($clientSecret)
$basic = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes($credentials))
try {
    $response = Invoke-RestMethod -Method Post -Uri "$authServer/oauth2/token" `
        -Headers @{ Authorization = "Basic $basic" } `
        -Body @{
            grant_type    = 'authorization_code'
            code          = $code
            redirect_uri  = $redirectUri
            code_verifier = $codeVerifier
        }
} catch {
    # O corpo da resposta traz o erro do OAuth (ex.: invalid_grant); sem corpo, mostra o erro de rede.
    $detail = $_.Exception.Message
    if ($_.ErrorDetails.Message) {
        $detail = "$detail $($_.ErrorDetails.Message)"
    } elseif ($_.Exception.Response -is [Net.HttpWebResponse]) {
        # O PowerShell 5.1 pode deixar o ErrorDetails vazio: lê o corpo direto da resposta.
        $stream = $_.Exception.Response.GetResponseStream()
        if ($stream.CanSeek) { $stream.Position = 0 }
        $detail = "$detail $((New-Object IO.StreamReader $stream).ReadToEnd())"
    }
    Exit-WithError "a troca do code falhou. $detail"
}

# 6. Área de transferência
Set-Clipboard -Value $response.access_token
Write-Host "Access token copiado. Expira em $($response.expires_in) segundos." -ForegroundColor Green

# 7. Claims (opcional)
if ($ShowClaims) {
    $claims = Get-JwtClaims $response.access_token
    [PSCustomObject]@{
        sub   = $claims.sub
        iss   = $claims.iss
        exp   = [DateTimeOffset]::FromUnixTimeSeconds($claims.exp).LocalDateTime
        scope = $claims.scope -join ' '
        cpf   = $claims.cpf
    } | Format-List
}
