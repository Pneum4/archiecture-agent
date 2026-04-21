$raw = [System.Console]::In.ReadToEnd()
$json = $raw | ConvertFrom-Json
$fp = $json.tool_input.file_path

# docs/plans/ 내부 쓰기는 항상 허용 (plan 파일 및 .reviewed 마커 생성)
if ($fp -match "docs.plans") {
    Write-Output '{"continue": true}'
    exit
}

# 1단계: 계획 파일 존재 확인
$planFiles = Get-ChildItem -Path "docs/plans" -Filter "*.md" -ErrorAction SilentlyContinue
if (-not $planFiles) {
    Write-Output '{"continue": false, "stopReason": "[1단계 미완료] code-plan-architect 에이전트로 docs/plans/ 에 계획 파일을 먼저 생성하세요."}'
    exit
}

# 2단계: adversarial-review 통과 확인
$reviewed = Test-Path "docs/plans/.reviewed"
if (-not $reviewed) {
    Write-Output '{"continue": false, "stopReason": "[2단계 미완료] /codex:adversarial-review 명령으로 계획서 검증을 먼저 통과해야 합니다. 검증 통과 시 docs/plans/.reviewed 마커가 생성됩니다."}'
    exit
}

Write-Output '{"continue": true}'
