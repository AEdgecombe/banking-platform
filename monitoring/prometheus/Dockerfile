# Prometheus with the AWS scrape config baked in (ECS has no handy file mounts).
FROM prom/prometheus:v3.15.1
COPY prometheus-aws.yml /etc/prometheus/prometheus.yml
