# Grafana with data sources, dashboards and alerting baked in, for ECS. Docker Compose mounts
# the same files instead of using this image.
FROM grafana/grafana:12.4.15
COPY provisioning /etc/grafana/provisioning
COPY dashboards /var/lib/grafana/dashboards
