$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
python -m uvicorn app.main:app --port 8010
