# Cria um consentimento e obtém um access token do auth-server pelo fluxo authorization code + PKCE.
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

# A Ana, usuária de demonstração (application-dev.yaml).
$customerCpf = '52998224725'

# Os escopos do pedido precisam ser exatamente os das permissões do consentimento.
$permissionByScope = @{
    accounts     = 'ACCOUNTS_READ'
    balances     = 'ACCOUNTS_BALANCES_READ'
    transactions = 'ACCOUNTS_TRANSACTIONS_READ'
}

function Exit-WithError([string] $Message) {
    Write-Host "Erro: $Message" -ForegroundColor Red
    exit 1
}

# Base64 que pode ir na URL: troca + e / por - e _ e tira o = do final.
function ConvertTo-Base64Url([byte[]] $Bytes) {
    [Convert]::ToBase64String($Bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

# O corpo da resposta traz o motivo (ex.: invalid_grant); sem corpo, sobra o erro de rede.
function Get-ErrorDetail($ErrorRecord) {
    $detail = $ErrorRecord.Exception.Message
    if ($ErrorRecord.ErrorDetails.Message) {
        $detail = "$detail $($ErrorRecord.ErrorDetails.Message)"
    } elseif ($ErrorRecord.Exception.Response -is [Net.HttpWebResponse]) {
        # O PowerShell 5.1 pode deixar o ErrorDetails vazio: lê o corpo direto da resposta.
        $stream = $ErrorRecord.Exception.Response.GetResponseStream()
        if ($stream.CanSeek) { $stream.Position = 0 }
        $detail = "$detail $((New-Object IO.StreamReader $stream).ReadToEnd())"
    }
    $detail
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

# 1. Permissões do consentimento, a partir dos escopos pedidos (o openid não é de dados)
$requestedScopes = @($Scope -split '\s+' | Where-Object { $_ })
$permissions = @(foreach ($name in $requestedScopes) {
    if ($name -ceq 'openid') { continue }
    if (-not $permissionByScope.ContainsKey($name)) {
        Exit-WithError "escopo desconhecido: $name. Use openid, accounts, balances e transactions."
    }
    $permissionByScope[$name]
})

# 2. Token da própria receptora (client_credentials), só para a API de consentimentos.
# client_secret_basic: id e segredo vão no cabeçalho.
$credentials = [Uri]::EscapeDataString($clientId) + ':' + [Uri]::EscapeDataString((Get-ClientSecret))
$basic = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes($credentials))
try {
    $clientToken = Invoke-RestMethod -Method Post -Uri "$authServer/oauth2/token" `
        -Headers @{ Authorization = "Basic $basic" } `
        -Body @{ grant_type = 'client_credentials'; scope = 'consents' }
} catch {
    Exit-WithError "o token da receptora falhou. $(Get-ErrorDetail $_)"
}

# 3. Consentimento: criado antes de a cliente entrar, aguardando a autorização dela
$consentRequest = @{
    data = @{
        loggedUser         = @{ document = @{ identification = $customerCpf; rel = 'CPF' } }
        permissions        = $permissions
        expirationDateTime = (Get-Date).ToUniversalTime().AddMonths(6).ToString('yyyy-MM-ddTHH:mm:ssZ')
    }
} | ConvertTo-Json -Depth 5
try {
    $consent = Invoke-RestMethod -Method Post -Uri "$authServer/open-banking/consents/v1/consents" `
        -Headers @{ Authorization = "Bearer $($clientToken.access_token)" } `
        -ContentType 'application/json' -Body $consentRequest
} catch {
    Exit-WithError "a criação do consentimento falhou. $(Get-ErrorDetail $_)"
}
$consentId = $consent.data.consentId
$authorizationScope = ($requestedScopes + "consent:$consentId") -join ' '
Write-Host "Consentimento criado: $consentId"

# 4. PKCE e state
$codeVerifier = New-RandomValue
$codeChallenge = Get-CodeChallenge $codeVerifier
$state = New-RandomValue

# 5. Autorização no navegador
$authorizeUrl = "$authServer/oauth2/authorize?response_type=code" +
    "&client_id=$clientId" +
    "&redirect_uri=$([Uri]::EscapeDataString($redirectUri))" +
    "&scope=$([Uri]::EscapeDataString($authorizationScope))" +
    "&state=$state" +
    "&code_challenge=$codeChallenge" +
    '&code_challenge_method=S256'

Write-Host 'Abrindo o navegador. Entre como ana, confira os dados do pedido e clique em Autorizar.'
Write-Host 'No final, o navegador mostra um erro de conexão: é esperado, nada roda na porta 8090 ainda.'
Start-Process $authorizeUrl

# 6. Code: aceita a URL inteira ou só o code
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

# 7. Troca do code pelo token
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
    Exit-WithError "a troca do code falhou. $(Get-ErrorDetail $_)"
}

# 8. Área de transferência
Set-Clipboard -Value $response.access_token
Write-Host "Access token copiado. Expira em $($response.expires_in) segundos." -ForegroundColor Green

# 9. Claims (opcional)
if ($ShowClaims) {
    $claims = Get-JwtClaims $response.access_token
    [PSCustomObject]@{
        sub        = $claims.sub
        iss        = $claims.iss
        exp        = [DateTimeOffset]::FromUnixTimeSeconds($claims.exp).LocalDateTime
        scope      = $claims.scope -join ' '
        cpf        = $claims.cpf
        consent_id = $claims.consent_id
    } | Format-List
}
