# 在独立目录中打包已提交的桌面插件和同版本网关。示例见 docs/versioning.md。
param([Parameter(Mandatory)][string]$OutputDir)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = Split-Path $PSScriptRoot -Parent
$versionJson = & node (Join-Path $PSScriptRoot 'version.mjs') check
if ($LASTEXITCODE -ne 0) { throw '版本校验失败' }
$version = ($versionJson | ConvertFrom-Json).version
$name = "dsh-remote-plugin-$version"
$out = (New-Item -ItemType Directory -Path $OutputDir).FullName
$source = Join-Path $out 'source'
$snapshot = Join-Path $out 'source.zip'
$bundle = Join-Path $out $name
$zip = Join-Path $out "$name.zip"

# 只取 HEAD 指定的文件，排除本地配置、依赖、日志和构建中间产物。
& git -C $repo archive --format=zip "--output=$snapshot" HEAD -- `
    package.json pnpm-lock.yaml pnpm-workspace.yaml docs/plugin-install.md `
    packages/plugin/package.json packages/plugin/cordis.patch.yml packages/plugin/lib packages/plugin/scripts `
    packages/plugin/locale packages/plugin/icon.svg packages/plugin/README.md `
    packages/gateway/package.json packages/gateway/src packages/gateway/assets
if ($LASTEXITCODE -ne 0) { throw '导出插件源码失败' }
[IO.Compression.ZipFile]::ExtractToDirectory($snapshot, $source)
foreach ($manifest in 'package.json', 'packages/plugin/package.json', 'packages/gateway/package.json') {
    $pkg = Get-Content -LiteralPath (Join-Path $source $manifest) -Raw | ConvertFrom-Json
    if ($pkg.version -ne $version) { throw "$manifest 与发布版本不一致，请先提交升版结果" }
}

# hoisted 布局让解压后的包不依赖本机 pnpm store 或目录链接。
& pnpm --dir $source install --prod --frozen-lockfile --ignore-scripts --config.node-linker=hoisted
if ($LASTEXITCODE -ne 0) { throw '安装网关运行依赖失败' }
$modules = Join-Path $bundle 'node_modules'
New-Item -ItemType Directory -Path $modules | Out-Null
Copy-Item -LiteralPath (Join-Path $source 'docs/plugin-install.md') -Destination (Join-Path $bundle 'README.md')
Copy-Item -LiteralPath (Join-Path $source 'packages') -Destination $bundle -Recurse
Get-ChildItem -LiteralPath (Join-Path $source 'node_modules') -Directory |
    Where-Object { -not $_.Name.StartsWith('.') } |
    Copy-Item -Destination $modules -Recurse
if (Get-ChildItem -LiteralPath $bundle -Recurse -Force -Attributes ReparsePoint) {
    throw '运行依赖中含有链接，无法生成可移植的插件包'
}
[IO.Compression.ZipFile]::CreateFromDirectory($bundle, $zip, [IO.Compression.CompressionLevel]::Optimal, $true)

# 在新目录验证归档可直接载入，避免解析到构建目录的模块。
$check = Join-Path $out 'check'
[IO.Compression.ZipFile]::ExtractToDirectory($zip, $check)
Push-Location -LiteralPath (Join-Path $check $name)
try {
    & node --input-type=module -e "await import('./packages/plugin/lib/index.js'); await import('./packages/gateway/src/server.ts')"
    if ($LASTEXITCODE -ne 0) { throw '解压后插件或网关载入失败' }
} finally {
    Pop-Location
}
Get-FileHash -LiteralPath $zip
