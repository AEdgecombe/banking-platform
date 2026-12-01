variable "name" {
  type = string
}

variable "subnet_ids" {
  description = "Data-tier subnets (no internet route)."
  type        = list(string)
}

variable "security_group_id" {
  description = "Data-tier security group."
  type        = string
}

variable "db_instance_class" {
  type    = string
  default = "db.t4g.micro"
}

variable "cache_node_type" {
  type    = string
  default = "cache.t4g.micro"
}

variable "multi_az" {
  description = "Standby database in the second AZ. Doubles the database cost."
  type        = bool
  default     = false
}

variable "deletion_protection" {
  description = "Protect the database from terraform destroy and keep a final snapshot."
  type        = bool
  default     = false
}
