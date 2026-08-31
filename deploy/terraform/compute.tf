#############################################
# Instances
#############################################

resource "aws_key_pair" "operator" {
  key_name   = "${var.project}-key"
  public_key = file(var.ssh_public_key_path)
}

# Image registry. ECR rather than Docker Hub so images are private and pulls need no
# credentials beyond the instance's own IAM role.
resource "aws_ecr_repository" "services" {
  for_each = toset(["gateway", "judge-service", "duel-service", "user-service", "web"])

  name                 = "${var.project}/${each.key}"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = true
  }
}

# Keep only the last 10 images per service; untagged layers are pure storage cost.
resource "aws_ecr_lifecycle_policy" "cleanup" {
  for_each   = aws_ecr_repository.services
  repository = each.value.name

  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "keep the 10 most recent images"
      selection    = { tagStatus = "any", countType = "imageCountMoreThan", countNumber = 10 }
      action       = { type = "expire" }
    }]
  })
}

# The app box pulls images, so it needs read access to ECR — via a role, not keys on disk.
resource "aws_iam_role" "app" {
  name = "${var.project}-app-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ec2.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_role_policy_attachment" "app_ecr" {
  role       = aws_iam_role.app.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonEC2ContainerRegistryReadOnly"
}

resource "aws_iam_instance_profile" "app" {
  name = "${var.project}-app-profile"
  role = aws_iam_role.app.name
}

# The judge box gets NO role at all. It runs untrusted code, so it must have no AWS
# credentials to steal — an escape there should reach nothing else in the account.
resource "aws_instance" "judge" {
  ami                    = data.aws_ami.ubuntu.id
  instance_type          = var.judge_instance_type
  subnet_id              = aws_subnet.public.id
  vpc_security_group_ids = [aws_security_group.judge.id]
  key_name               = aws_key_pair.operator.key_name

  root_block_device {
    volume_size = 30 # Judge0's image alone is ~14 GB unpacked
    volume_type = "gp3"
    encrypted   = true
  }

  user_data = templatefile("${path.module}/user-data-judge.sh", {})

  tags = { Name = "${var.project}-judge", Role = "untrusted-code-execution" }
}

resource "aws_instance" "app" {
  ami                    = data.aws_ami.ubuntu.id
  instance_type          = var.app_instance_type
  subnet_id              = aws_subnet.public.id
  vpc_security_group_ids = [aws_security_group.app.id]
  key_name               = aws_key_pair.operator.key_name
  iam_instance_profile   = aws_iam_instance_profile.app.name

  root_block_device {
    volume_size = 20
    volume_type = "gp3"
    encrypted   = true
  }

  user_data = templatefile("${path.module}/user-data-app.sh", {})

  tags = { Name = "${var.project}-app", Role = "application" }
}

# A fixed public address. Without it the IP changes on every stop/start and every DNS
# record and config pointing at it goes stale. Free while attached to a running instance.
resource "aws_eip" "app" {
  instance = aws_instance.app.id
  domain   = "vpc"
  tags     = { Name = "${var.project}-app-eip" }
}
