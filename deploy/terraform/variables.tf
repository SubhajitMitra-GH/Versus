variable "project" {
  description = "Prefix for every resource name"
  type        = string
  default     = "versus"
}

variable "region" {
  description = "AWS region. Keep it near your players — latency is felt in a duel."
  type        = string
  default     = "eu-north-1"
}

variable "app_instance_type" {
  description = <<-EOT
    Runs four JVMs plus Postgres. t3.small (2 GB) fits with the heap limits set in the
    Dockerfile but leaves little headroom; t3.medium (4 GB) is the comfortable choice
    once there are real users.
  EOT
  type        = string
  default     = "t3.small"
}

variable "judge_instance_type" {
  description = <<-EOT
    Judge0 is CPU-bound: every submission builds a sandbox and compiles. t3.small is
    fine for a handful of concurrent duels and saturates at about three.
  EOT
  type        = string
  default     = "t3.small"
}

variable "operator_cidr" {
  description = <<-EOT
    Your public IP with /32, e.g. "203.0.113.4/32". SSH is limited to this.
    Find it with: curl https://checkip.amazonaws.com
    Home IPs change — when SSH stops working, this is why.
  EOT
  type        = string

  validation {
    condition     = var.operator_cidr != "0.0.0.0/0"
    error_message = "Refusing to open SSH to the whole internet. Use your own IP with /32."
  }
}

variable "ssh_public_key_path" {
  description = "Public half of the key you will SSH with, e.g. ~/.ssh/id_ed25519.pub"
  type        = string
  default     = "~/.ssh/id_ed25519.pub"
}
