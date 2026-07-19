output "app_url" {
  description = "Public URL of the application"
  value       = "http://${aws_lb.main.dns_name}"
}

output "backend_ecr_url" {
  description = "Push the backend image here"
  value       = aws_ecr_repository.backend.repository_url
}

output "frontend_ecr_url" {
  description = "Push the frontend image here"
  value       = aws_ecr_repository.frontend.repository_url
}

output "rds_endpoint" {
  value = aws_db_instance.postgres.address
}

output "uploads_bucket" {
  value = aws_s3_bucket.uploads.bucket
}
