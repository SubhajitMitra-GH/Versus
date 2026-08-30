output "app_public_ip" {
  description = "Where the site lives. Point DNS here."
  value       = aws_eip.app.public_ip
}

output "judge_private_ip" {
  description = "Judge0's address INSIDE the VPC. This is what JUDGE0_URL must use — the judge has no public route by design."
  value       = aws_instance.judge.private_ip
}

output "judge_public_ip" {
  description = "For SSH administration only. Port 2358 is not reachable from the internet."
  value       = aws_instance.judge.public_ip
}

output "ecr_registry" {
  description = "REGISTRY value for deploy/.env"
  value       = split("/", values(aws_ecr_repository.services)[0].repository_url)[0]
}

output "judge0_url" {
  description = "Paste straight into deploy/.env"
  value       = "http://${aws_instance.judge.private_ip}:2358"
}

output "ssh_app" {
  value = "ssh ubuntu@${aws_eip.app.public_ip}"
}

output "ssh_judge" {
  value = "ssh ubuntu@${aws_instance.judge.public_ip}"
}

output "estimated_monthly_cost_usd" {
  description = "Rough on-demand estimate; drawn from account credits first."
  value       = "~30 USD (2x t3.small ~15 each) + ~5 storage. Your $200 credits cover roughly 6 months."
}
