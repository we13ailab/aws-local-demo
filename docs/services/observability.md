# Local observability

The Floci EKS Helm release runs a local end-to-end telemetry stack alongside the API and worker:

- **Metrics:** Spring Boot Actuator and Micrometer expose Prometheus metrics at `/actuator/prometheus`. Prometheus scrapes the API and worker services every 15 seconds. Standard HTTP, JVM, and Hikari metrics are available along with business counters for orders, worker messages, outbox publishing, cache results, and reservation expiry. Prometheus scraping is the metrics path; OTLP metric pushing is disabled to avoid duplicate export.
- **Logs:** ECS structured application logs are written to container stdout. Grafana Alloy reads pod logs through a namespace-scoped Kubernetes Role and sends them to Loki. No node-level or host log access is required.
- **Traces:** Spring Boot OpenTelemetry instrumentation exports OTLP/HTTP traces to Tempo. Trace sampling is 100% in the local profile. Grafana has Prometheus, Loki, and Tempo data sources provisioned, with trace-to-log correlation configured.
- **Dashboards:** Grafana provisions Business Outcomes, Service Operations, and Logs & Traces dashboards in the FlashSale folder. The service dashboard separates API and worker series; business panels show order outcomes, worker processing, outbox outcomes, and cache hit ratio.

Run `bash scripts/deploy-floci-eks.sh` to deploy the stack and start local port forwards. The application dashboard is at `http://localhost:18080/dashboard`; Grafana is at `http://localhost:3000`. Grafana is anonymous read-only for local viewing. The generated admin password is stored with owner-only permissions at ignored `.local/grafana-admin-password`.

Prometheus, Loki, and Tempo data use pod-local `emptyDir` storage and are discarded when the observability pod is recreated. This stack is for local development and does not provide durable retention, alerting, HA, node logs, or real AWS managed-service metrics. AWS deployment must provide durable storage, workload identity, network policy, and a production telemetry/retention plan.
