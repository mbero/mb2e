# Kubernetes manifests (k3s)

mb2e, PostgreSQL and Artemis for a single-node k3s cluster, as plain YAML joined by Kustomize.
The monitoring stays in compose (`deploy/observability/`). Why: ADR 0020 and ADR 0021.

```text
deploy/k8s/
├── base/                    # shared by production and the rehearsal
│   ├── postgres.yaml        # StatefulSet, volume, Service
│   ├── artemis.yaml         # StatefulSet, volume, Service
│   ├── mb2e.yaml            # Deployment (Recreate), workspace volume, Service
│   ├── network-policy.yaml  # only mb2e reaches the database and the broker
│   └── init-roles.sh        # copy of deploy/postgres/init-roles.sh
├── overlays/
│   ├── mb2e/                # production: NodePorts 30080, 30081, 30432 for Caddy, Alloy and Grafana
│   └── mb2e-staging/        # rehearsal: no NodePort, no sync on start, no polling
├── lab/                     # practice namespace with a 192 MiB quota
├── monitoring/              # service account "alloy": read the kubelet metrics only
└── check.sh                 # render every folder; compare the two init scripts
```

## Secrets

No secret is in git. Create them on the server from the files that compose already uses, once per namespace:

```sh
ns=mb2e
cd <folder of docker-compose.yml>   # holds .env and secrets/
kubectl -n "$ns" create secret generic postgres-passwords \
  --from-file=postgres_password=secrets/postgres_password \
  --from-file=mb2e_db_password=secrets/mb2e_db_password \
  --from-file=mbve_db_password=secrets/mbve_db_password
kubectl -n "$ns" create secret generic mb2e-db-password --from-file=mb2e_db_password=secrets/mb2e_db_password
kubectl -n "$ns" create secret generic broker-password --from-file=broker_password=secrets/broker_password
kubectl -n "$ns" create secret generic mb2e-env --from-env-file=.env
```

The rehearsal needs no write token for the site repository: give `mb2e-staging` an environment file without it.

## Apply and check

```sh
deploy/k8s/check.sh                          # on the workstation or in CI
kubectl apply -k deploy/k8s/lab
kubectl apply -k deploy/k8s/overlays/mb2e-staging
kubectl -n mb2e-staging rollout status deployment/mb2e --timeout=5m
```

The manifests set `enableServiceLinks: false` on every pod: a Service named `mb2e` would otherwise add
variables such as `MB2E_PORT` and `MB2E_SERVICE_HOST`, in the prefix that the settings of mb2e use.
