variable "project" {
  description = "Project name used as a prefix for all resources"
  type        = string
  default     = "docuvault"
}

variable "region" {
  description = "AWS region"
  type        = string
  default     = "us-east-1"
}

variable "image_tag" {
  description = "Tag of the backend/frontend images in ECR"
  type        = string
  default     = "latest"
}

variable "db_password" {
  description = "Master password for the RDS Postgres instance"
  type        = string
  sensitive   = true
}

variable "jwt_secret" {
  description = "HS256 signing secret for JWTs (>= 32 characters)"
  type        = string
  sensitive   = true
}

variable "anthropic_api_key" {
  description = "Anthropic API key (Claude chat model)"
  type        = string
  sensitive   = true
}

variable "openai_api_key" {
  description = "OpenAI API key (embeddings)"
  type        = string
  sensitive   = true
}
