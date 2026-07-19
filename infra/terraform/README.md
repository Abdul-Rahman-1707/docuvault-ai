# DocuVault AI — AWS deployment (Terraform)

Provisions the full stack on AWS:

- **VPC** — 2 AZs, public subnets (ALB) + private subnets (everything else), single NAT gateway
- **ECS Fargate** — backend, frontend (nginx), and a single-node Kafka broker wired together through Cloud Map service discovery (`*.docuvault.local`)
- **RDS PostgreSQL 16** — with the `vector` extension created automatically on first boot
- **ElastiCache Redis** — rate limiting
- **S3** — document storage (backend runs with `STORAGE_TYPE=s3`, authenticated via the task IAM role — no static keys)
- **ALB** — routes `/api/*`, `/actuator/*`, `/swagger-ui/*` to the backend and everything else to the frontend
- **SSM Parameter Store** — API keys and secrets, injected into the task at startup

> Cost note: this is sized for a demo (~$3–4/day, dominated by NAT gateway + Fargate).
> Run `terraform destroy` when you're done. In production you'd use MSK instead of a
> Kafka container, Multi-AZ RDS, HTTPS with ACM, and per-AZ NAT gateways.

## Deploy

```bash
cd infra/terraform
terraform init

# 1. Create the ECR repos first so there's somewhere to push images
terraform apply -target=aws_ecr_repository.backend -target=aws_ecr_repository.frontend \
  -var db_password=... -var jwt_secret=... \
  -var anthropic_api_key=... -var openai_api_key=...

# 2. Build and push images
AWS_ACCOUNT=$(aws sts get-caller-identity --query Account --output text)
REGION=us-east-1
aws ecr get-login-password --region $REGION | docker login --username AWS \
  --password-stdin $AWS_ACCOUNT.dkr.ecr.$REGION.amazonaws.com

docker build ../../backend  -t $AWS_ACCOUNT.dkr.ecr.$REGION.amazonaws.com/docuvault-backend:latest --platform linux/amd64
docker build ../../frontend -t $AWS_ACCOUNT.dkr.ecr.$REGION.amazonaws.com/docuvault-frontend:latest --platform linux/amd64
docker push $AWS_ACCOUNT.dkr.ecr.$REGION.amazonaws.com/docuvault-backend:latest
docker push $AWS_ACCOUNT.dkr.ecr.$REGION.amazonaws.com/docuvault-frontend:latest

# 3. Provision everything else
terraform apply -var db_password=... -var jwt_secret=... \
  -var anthropic_api_key=... -var openai_api_key=...

# 4. Open the app
terraform output app_url
```

Tip: put the `-var` values in a `terraform.tfvars` file (gitignored) instead of typing them each time.
