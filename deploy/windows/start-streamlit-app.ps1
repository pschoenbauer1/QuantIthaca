param(
    [Parameter(Mandatory = $true)]
    [string]$AppName
)

$RepoRoot = "C:\path\to\QuantIthaca"
Set-Location $RepoRoot
& "$RepoRoot\.venv\Scripts\python.exe" "scripts\run_streamlit_app.py" $AppName
