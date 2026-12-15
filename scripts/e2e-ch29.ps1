# ch29 私密视频 API 验收脚本（PowerShell 5.1 兼容）
# 前置：本地后端 8080（worktree 后端），可连 dev 库。
# 覆盖：PRIVATE 上传落库 → 作者可见/他人不可见（防探测）→ PENDING 不能公开 →
#       管理员审批 → 转公开 → 他人可见 → 转私密 → 他人再不可见。
# 清理：finally 中删除测试视频（硬删）与两个测试用户。

$ErrorActionPreference = 'Stop'
$Base = 'http://localhost:8080'
$Stamp = Get-Date -Format 'yyyyMMddHHmmss'
$script:Passed = 0
$script:StepName = ''
$script:VideoId = $null
$script:UserAId = $null
$script:UserBId = $null
$script:TokenA = $null
$script:TokenB = $null
$script:TokenAdmin = $null

function Step([string]$name, [scriptblock]$body) {
    $script:StepName = $name
    & $body
    $script:Passed++
    Write-Host ("PASS {0}" -f $name) -ForegroundColor Green
}

function Invoke-Api([string]$method, [string]$uri, $token, $body) {
    # PS5.1 的 Invoke-RestMethod 会把无 charset 的响应体按 ISO-8859-1 解码（中文变乱码），
    # 这里用 HttpWebRequest 手动按 UTF-8 解码。
    $req = [System.Net.HttpWebRequest]::Create("$Base$uri")
    $req.Method = $method
    $req.ContentType = 'application/json'
    $req.Timeout = 60000
    if ($token) { $req.Headers.Add('Authorization', "Bearer $token") }
    if ($null -ne $body) {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Depth 5))
        $req.ContentLength = $bytes.Length
        $rs = $req.GetRequestStream()
        $rs.Write($bytes, 0, $bytes.Length)
        $rs.Close()
    }
    try {
        $resp = $req.GetResponse()
    } catch [System.Net.WebException] {
        $resp = $_.Exception.Response
        if ($null -eq $resp) { throw }
    }
    $ms = New-Object System.IO.MemoryStream
    $resp.GetResponseStream().CopyTo($ms)
    $txt = [System.Text.Encoding]::UTF8.GetString($ms.ToArray())
    if ([int]$resp.StatusCode -ge 400) {
        throw ("HTTP {0}: {1}" -f [int]$resp.StatusCode, $txt)
    }
    return ($txt | ConvertFrom-Json)
}

function Assert-True([bool]$cond, [string]$msg) {
    if (-not $cond) { throw $msg }
}

function Cleanup {
    if ($null -eq $script:TokenAdmin) { return }
    if ($null -ne $script:VideoId) {
        try {
            $r = Invoke-Api DELETE "/api/admin/videos/$($script:VideoId)" $script:TokenAdmin $null
            Write-Host ("CLEANUP video {0}: code={1}" -f $script:VideoId, $r.code) -ForegroundColor Cyan
        } catch { Write-Host ("CLEANUP video {0} FAILED: {1}" -f $script:VideoId, $_.Exception.Message) -ForegroundColor Yellow }
    }
    foreach ($uid in @($script:UserAId, $script:UserBId)) {
        if ($null -ne $uid) {
            try {
                $r = Invoke-Api DELETE "/api/admin/users/$uid" $script:TokenAdmin $null
                Write-Host ("CLEANUP user {0}: code={1}" -f $uid, $r.code) -ForegroundColor Cyan
            } catch { Write-Host ("CLEANUP user {0} FAILED: {1}" -f $uid, $_.Exception.Message) -ForegroundColor Yellow }
        }
    }
}

function Main {
    $userA = "ch29a$Stamp"
    $userB = "ch29b$Stamp"
    $pass = 'Passw0rd!123'

    Step '注册作者 A' {
        $r = Invoke-Api POST '/api/auth/register' $null @{ username = $userA; password = $pass }
        Assert-True ($r.code -eq 200) "注册 A 失败: $($r.message)"
    }
    Step '注册观众 B' {
        $r = Invoke-Api POST '/api/auth/register' $null @{ username = $userB; password = $pass }
        Assert-True ($r.code -eq 200) "注册 B 失败: $($r.message)"
    }
    Step 'A 登录' {
        $r = Invoke-Api POST '/api/auth/login' $null @{ username = $userA; password = $pass }
        Assert-True ($r.code -eq 200) "A 登录失败: $($r.message)"
        $script:TokenA = $r.data.token
        $script:UserAId = $r.data.userId
    }
    Step 'B 登录' {
        $r = Invoke-Api POST '/api/auth/login' $null @{ username = $userB; password = $pass }
        Assert-True ($r.code -eq 200) "B 登录失败: $($r.message)"
        $script:TokenB = $r.data.token
        $script:UserBId = $r.data.userId
    }
    Step '管理员登录' {
        $r = Invoke-Api POST '/api/admin/login' $null @{ username = 'admin'; password = 'admin123' }
        Assert-True ($r.code -eq 200) "管理员登录失败: $($r.message)"
        $script:TokenAdmin = $r.data.token
    }

    Step 'A 初始化上传（visibility=PRIVATE）' {
        $rng = New-Object System.Security.Cryptography.RNGCryptoServiceProvider
        $script:bytes64k = New-Object byte[] 65536
        $rng.GetBytes($script:bytes64k)
        $md5 = [System.Security.Cryptography.MD5]::Create()
        $script:FileMd5 = ([System.BitConverter]::ToString($md5.ComputeHash($script:bytes64k))).Replace('-', '').ToLower()
        $r = Invoke-Api POST '/api/upload/init' $script:TokenA @{
            fileMd5      = $script:FileMd5
            fileName     = 'ch29-e2e.mp4'
            fileSize     = 65536
            chunkSize    = 1048576
            totalChunks  = 1
            title        = "ch29 E2E 私密视频 $Stamp"
            description  = 'ch29 E2E 测试视频，测完即删'
            visibility   = 'PRIVATE'
        }
        Assert-True ($r.code -eq 200) "init 失败: $($r.message)"
        Assert-True (-not $r.data.uploaded) '意外命中秒传'
        $script:UploadId = $r.data.uploadId
        Assert-True ($null -ne $uploadId) 'uploadId 为空'
    }
    Step 'A 上传分片（multipart）' {
        Add-Type -AssemblyName System.Net.Http
        $client = New-Object System.Net.Http.HttpClient
        $client.Timeout = [TimeSpan]::FromSeconds(30)
        $client.DefaultRequestHeaders.Authorization = New-Object System.Net.Http.Headers.AuthenticationHeaderValue('Bearer', $script:TokenA)
        try {
            $content = New-Object System.Net.Http.MultipartFormDataContent
            $content.Add((New-Object System.Net.Http.StringContent($script:UploadId)), 'uploadId')
            $content.Add((New-Object System.Net.Http.StringContent('0')), 'chunkIndex')
            $content.Add((New-Object System.Net.Http.ByteArrayContent(, $script:bytes64k)), 'chunk', 'ch29-e2e.mp4')
            $resp = $client.PostAsync("$Base/api/upload/chunk", $content).GetAwaiter().GetResult()
            $txt = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            Assert-True ($resp.IsSuccessStatusCode) "chunk HTTP $($resp.StatusCode): $txt"
            $r = $txt | ConvertFrom-Json
            Assert-True ($r.code -eq 200) "chunk 失败: $($r.message)"
        } finally { $client.Dispose() }
    }
    Step 'A 合并分片 → videoId' {
        $r = Invoke-Api POST '/api/upload/merge' $script:TokenA @{ uploadId = $script:UploadId; fileMd5 = $script:FileMd5 }
        Assert-True ($r.code -eq 200) "merge 失败: $($r.message)"
        $script:VideoId = $r.data.videoId
        Assert-True ($null -ne $script:VideoId -and $script:VideoId -gt 0) "videoId 非法: $($r.data.videoId)"
    }

    Step '作者主页列表显示 PRIVATE + PENDING' {
        $r = Invoke-Api GET "/api/users/$($script:UserAId)/videos?pageNum=1&pageSize=20" $script:TokenA $null
        Assert-True ($r.code -eq 200) "主页列表失败: $($r.message)"
        $v = $r.data.records | Where-Object { $_.id -eq $script:VideoId }
        Assert-True ($null -ne $v) '作者主页列表未包含新视频'
        Assert-True ($v.visibility -eq 'PRIVATE') "visibility=$($v.visibility)，应为 PRIVATE"
        Assert-True ($v.reviewStatus -eq 'PENDING') "reviewStatus=$($v.reviewStatus)，应为 PENDING"
    }
    Step '作者访问详情可见 PRIVATE' {
        $r = Invoke-Api GET "/api/videos/$($script:VideoId)" $script:TokenA $null
        Assert-True ($r.code -eq 200) "作者详情失败: $($r.message)"
        Assert-True ($r.data.visibility -eq 'PRIVATE') "详情 visibility=$($r.data.visibility)"
        Assert-True ($r.data.reviewStatus -eq 'PENDING') "详情 reviewStatus=$($r.data.reviewStatus)"
    }
    Step 'B 访问详情被拒（防探测）' {
        $r = Invoke-Api GET "/api/videos/$($script:VideoId)" $script:TokenB $null
        Assert-True ($r.code -eq 500 -and $r.message -match '视频不存在') "B 详情返回 code=$($r.code) message=$($r.message)"
    }
    Step '匿名访问详情被拒（防探测）' {
        $r = Invoke-Api GET "/api/videos/$($script:VideoId)" $null $null
        Assert-True ($r.code -eq 500 -and $r.message -match '视频不存在') "匿名详情返回 code=$($r.code) message=$($r.message)"
    }
    Step 'B 看 A 主页列表看不到该视频' {
        $r = Invoke-Api GET "/api/users/$($script:UserAId)/videos?pageNum=1&pageSize=20" $script:TokenB $null
        Assert-True ($r.code -eq 200) "B 看主页列表失败: $($r.message)"
        $v = $r.data.records | Where-Object { $_.id -eq $script:VideoId }
        Assert-True ($null -eq $v) 'B 竟然在 A 主页看到 PRIVATE 视频'
    }
    Step '公开视频列表看不到该视频' {
        $r = Invoke-Api GET '/api/videos?pageNum=1&pageSize=50' $null $null
        Assert-True ($r.code -eq 200) "公开列表失败: $($r.message)"
        $v = $r.data.records | Where-Object { $_.id -eq $script:VideoId }
        Assert-True ($null -eq $v) '公开列表竟包含 PRIVATE 视频'
    }
    Step '非作者切换可见性被拒（防探测）' {
        $r = Invoke-Api POST "/api/videos/$($script:VideoId)/visibility" $script:TokenB @{ visibility = 'PUBLIC' }
        Assert-True ($r.code -eq 500 -and $r.message -match '视频不存在') "非作者切换返回 code=$($r.code) message=$($r.message)"
    }
    Step 'PENDING 视频转公开被拒' {
        $r = Invoke-Api POST "/api/videos/$($script:VideoId)/visibility" $script:TokenA @{ visibility = 'PUBLIC' }
        Assert-True ($r.code -eq 500 -and $r.message -match '审核通过后才能公开') "PENDING 转公开返回 code=$($r.code) message=$($r.message)"
    }
    Step '管理员审批通过' {
        $r = Invoke-Api PUT "/api/admin/videos/$($script:VideoId)/approve" $script:TokenAdmin $null
        Assert-True ($r.code -eq 200) "审批失败: code=$($r.code) message=$($r.message)"
    }
    Step '作者转公开成功' {
        $r = Invoke-Api POST "/api/videos/$($script:VideoId)/visibility" $script:TokenA @{ visibility = 'PUBLIC' }
        Assert-True ($r.code -eq 200) "转公开失败: code=$($r.code) message=$($r.message)"
    }
    Step '转公开后 B 详情可见 PUBLIC' {
        $r = Invoke-Api GET "/api/videos/$($script:VideoId)" $script:TokenB $null
        Assert-True ($r.code -eq 200) "B 看公开视频失败: $($r.message)"
        Assert-True ($r.data.visibility -eq 'PUBLIC') "visibility=$($r.data.visibility)"
    }
    Step '转公开后进入公开列表' {
        $r = Invoke-Api GET '/api/videos?pageNum=1&pageSize=50' $null $null
        $v = $r.data.records | Where-Object { $_.id -eq $script:VideoId }
        Assert-True ($null -ne $v) '公开列表未包含已公开视频'
    }
    Step '作者转私密成功' {
        $r = Invoke-Api POST "/api/videos/$($script:VideoId)/visibility" $script:TokenA @{ visibility = 'PRIVATE' }
        Assert-True ($r.code -eq 200) "转私密失败: code=$($r.code) message=$($r.message)"
    }
    Step '转私密后 B 再不可见' {
        $r = Invoke-Api GET "/api/videos/$($script:VideoId)" $script:TokenB $null
        Assert-True ($r.code -eq 500 -and $r.message -match '视频不存在') "转私密后 B 仍可见: code=$($r.code) message=$($r.message)"
    }
}

try {
    Main
    Write-Host ""
    Write-Host ("ALL PASSED: {0} steps" -f $script:Passed) -ForegroundColor Green
    exit 0
} catch {
    Write-Host ""
    Write-Host ("FAILED at [{0}]: {1}" -f $script:StepName, $_.Exception.Message) -ForegroundColor Red
    Write-Host ("passed before failure: {0}" -f $script:Passed)
    exit 1
} finally {
    Cleanup
}
