variable "region" {
  description = "Your project's selected Region (AWS Settings > View all projects > Overview > Additional Info)."
  type        = string
}

variable "image_tag" {
  description = "Git commit SHA of the images to run. The pipeline sets this."
  type        = string
}

variable "desired_count" {
  description = "Tasks per service. Use 2 for the week 10 AZ-failure drill."
  type        = number
  default     = 1
}

variable "db_multi_az" {
  type    = bool
  default = false
}
