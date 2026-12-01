variable "name" {
  description = "Prefix for resource names."
  type        = string
}

variable "cidr" {
  description = "VPC address range."
  type        = string
  default     = "10.0.0.0/16"
}
