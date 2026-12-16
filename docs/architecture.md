# Zero-trust PoC on minikube + Istio

## Repo layout

```
backend/, frontend/     Spring Boot apps (Java 25, Maven), multi-stage Dockerfile (non-root, uid 10001)
k8s/base/               Deployments, Services, ServiceAccounts, ConfigMaps, Gateway + VirtualServices
k8s/zero-trust/         every zero-trust policy: mTLS, authorization, JWT rules, egress lock, NetworkPolicies
terraform/platform/     stage 1: namespaces (labels), Istio Helm releases
terraform/workloads/    stage 2: generated secrets, edge TLS cert, Keycloak realm, everything under k8s/
scripts/podman-dns.sh   CoreDNS fix for the Podman driver
Makefile, README.md
```

Two Terraform stages because `kubernetes_manifest` needs the Istio CRDs to exist at plan time.
Stage-1 namespaces carry their labels before any pod exists.

## Architecture

```mermaid
flowchart LR
    browser([Browser])

    subgraph ingress [istio-ingress]
        gw[Gateway]
    end
    subgraph apps [apps]
        fe[frontend]
        be[backend]
    end
    subgraph data [data]
        pg[(Postgres)]
    end
    subgraph iam [iam]
        kc[Keycloak]
    end

    browser -- TLS 1.3 --> gw
    gw --> fe
    gw -- login pages --> kc
    fe -- user JWT --> be
    be --> pg
    fe -. tokens .-> kc
    be -. signing keys .-> kc
```

Every arrow inside the cluster is mTLS between sidecars, and nothing else is allowed.
Workload namespaces (`apps`, `data`, `iam`): sidecar injected, Pod Security `restricted`, one ServiceAccount per workload.
Users: `alice` (reader, writer) and `bob` (reader).

## Zero-trust principle → mechanism

| Principle (NIST SP 800-207) | Mechanism in PoC |
|---|---|
| Never trust the network; secure all comms | Mesh-wide `PeerAuthentication` STRICT mTLS; TLS 1.3 at edge |
| Every workload has a strong identity | Per-workload ServiceAccount → SPIFFE ID in Istio cert (auto-rotated) |
| Every user is authenticated | Keycloak OIDC, auth code + PKCE, confidential client, no password grant |
| Verify explicitly, every request, at every hop | JWT checked by backend sidecar (`RequestAuthentication`) **and** by Spring resource server (iss, aud, signature, expiry) |
| Least privilege / default deny | Mesh-wide allow-nothing `AuthorizationPolicy`; explicit allows per caller identity, method, path and valid user token; roles checked once, in the backend; Keycloak paths limited per caller; DB role `SELECT, INSERT` on one table |
| Per-session, short-lived access | 5-min access tokens; Istio certs rotate automatically |
| Micro-segmentation / assume breach | Calico `NetworkPolicy` default-deny ingress+egress per namespace with explicit allows (L3/L4 layer under Istio L7) |
| Egress control | `Sidecar` resource in `istio-system` with `outboundTrafficPolicy: REGISTRY_ONLY` |
| Least privilege for pods | PSA `restricted` + Istio CNI (no privileged init container), non-root, drop ALL caps, seccomp RuntimeDefault, read-only root fs where possible, resource limits |
| No secrets in git | Terraform `random_password` → Secrets (DB, Keycloak admin, OIDC client secret, demo user passwords) |
| Monitor and log everything | Envoy JSON access logs on all proxies (shows `rbac_access_denied` on blocked calls) |

## Components

**backend** (`apps`, SA `backend`): a small REST API that lists and adds notes, stored in Postgres.
It only accepts valid Keycloak tokens: readers may list notes, writers may also add them.

**frontend** (`apps`, SA `frontend`): the web page. Users log in through Keycloak, see the notes and add one.
It calls the backend with the user's own token; the browser never sees that token.

**postgres** (`data`, SA `postgres`): the database that stores the notes. The backend connects with its own account,
which may only read and add notes; the sidecars encrypt the connection.

**keycloak** (`iam`, SA `keycloak`): the login service. Users sign in here, and it issues short-lived tokens
(5 minutes) that say who the user is and which roles they have. Its admin console is not reachable from outside.

**Istio**: the service mesh. It puts a proxy (sidecar) next to every workload that gives it an identity,
encrypts its traffic and enforces the policies below. Its gateway is the only way in from outside.

## Zero-trust policies

All in `k8s/zero-trust/`:

- **Mesh-wide:** every connection must use mutual TLS, nothing is allowed unless a rule below allows it,
  and workloads cannot reach the internet.
- **Gateway:** open to everyone; it is the front door.
- **frontend:** accepts requests only from the gateway.
- **backend:** accepts requests only from the frontend, and only with a valid Keycloak token of a logged-in user.
  The backend itself decides what each role may do.
- **postgres:** accepts connections only from the backend.
- **keycloak:** browsers get the login pages, never the admin console. The frontend and backend may call
  only the endpoints they need (tokens, signing keys, user info).
- **Network layer:** a second, independent check by Kubernetes NetworkPolicies. Each namespace blocks all traffic
  except DNS, the mesh control plane and the arrows in the diagram.

## Out of scope (named for the blog's "next steps")

- Vault dynamic DB credentials
- Device posture
- Image signing and digest pinning
- cert-manager
- OPA / external authorization
- Kiali / Grafana
- Persistent volumes
- High availability
- CI
