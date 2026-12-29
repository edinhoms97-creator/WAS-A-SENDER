$ErrorActionPreference = 'Stop'
$env:WAS_GROUP_TOOLS_TEST_MODE = 'dashboard'
$groupToolsTest = Join-Path $PSScriptRoot 'test-group-tools.ps1'
if (!(Test-Path -LiteralPath $groupToolsTest)) { throw "Harness Chromium de ferramentas não encontrado: $groupToolsTest" }
. $groupToolsTest
