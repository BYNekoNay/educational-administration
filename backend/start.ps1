# EduAdmin server startup
# Usage: cd backend && .\start.ps1

$env:JWT_SECRET = "dev-local-secret-key-for-edu-admin-2026"
$env:DB_PASSWORD = "123456"

Write-Host "[>] Starting backend on port 8080..."
mvn.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8080"
