# Floci dashboard

**Local inspection tool.** The dashboard helps inspect queues, topics, tables, buckets, and other emulated resources. It supplements the CLI and automated checks in each service guide.

After `docker compose up --build -d`, open:

```text
http://localhost:4566/_floci/ui
```

Floci starts its console sidecar on demand and redirects to port 4500. The Docker socket mount in `compose.yaml` enables this behavior. The Compose file publishes Floci on loopback, so the local console is not exposed to the wider network. [Floci web console](https://floci.io/floci/ui/)
