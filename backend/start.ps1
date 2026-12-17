# EduAdmin server startup
# Usage: cd backend && .\start.ps1

$env:JWT_SECRET = "dev-local-secret-key-for-edu-admin-2026"
$env:DB_PASSWORD = "123456"

Write-Host "[>] Starting backend on port 8080..."
# 显式指定 dev profile：默认 profile 会刷出大量演示日志，本地开发噪音大
mvn.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8080 --spring.profiles.active=dev"
