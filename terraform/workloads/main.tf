# Stage 2: secrets, edge certificate and every manifest under k8s/.

terraform {
  required_version = ">= 1.10"
  required_providers {
    kubernetes = { source = "hashicorp/kubernetes", version = "~> 3.6" }
    random     = { source = "hashicorp/random", version = "~> 3.9" }
    tls        = { source = "hashicorp/tls", version = "~> 4.4" }
  }
}

variable "kube_context" {
  description = "kubeconfig context, equal to the minikube profile name"
  type        = string
  default     = "zt"
}

provider "kubernetes" {
  config_path    = "~/.kube/config"
  config_context = var.kube_context
}

locals {
  app_host  = "app.localtest.me"
  auth_host = "auth.localtest.me"
  k8s_dir   = "${path.module}/../../k8s"

  manifests = merge([
    for f in fileset(local.k8s_dir, "**/*.yaml") : {
      for m in provider::kubernetes::manifest_decode_multi(file("${local.k8s_dir}/${f}")) :
      "${m.kind}/${try(m.metadata.namespace, "")}/${m.metadata.name}" => m
    }
  ]...)
}

# --- Generated secrets, for PoC purposes only ---

resource "random_password" "this" {
  for_each = toset(["postgres_admin", "notes_app_db", "keycloak_admin", "oidc_client", "alice", "bob"])
  length   = 24
  special  = false
}

resource "kubernetes_secret_v1" "postgres" {
  metadata {
    name      = "postgres"
    namespace = "data"
  }
  data = {
    POSTGRES_PASSWORD = random_password.this["postgres_admin"].result
    APP_DB_PASSWORD   = random_password.this["notes_app_db"].result
  }
}

resource "kubernetes_secret_v1" "backend_db" {
  metadata {
    name      = "backend-db"
    namespace = "apps"
  }
  data = { DB_PASSWORD = random_password.this["notes_app_db"].result }
}

resource "kubernetes_secret_v1" "frontend_oidc" {
  metadata {
    name      = "frontend-oidc"
    namespace = "apps"
  }
  data = { OIDC_CLIENT_SECRET = random_password.this["oidc_client"].result }
}

resource "kubernetes_secret_v1" "keycloak_admin" {
  metadata {
    name      = "keycloak-admin"
    namespace = "iam"
  }
  data = {
    KC_BOOTSTRAP_ADMIN_USERNAME = "admin"
    KC_BOOTSTRAP_ADMIN_PASSWORD = random_password.this["keycloak_admin"].result
  }
}

resource "kubernetes_secret_v1" "keycloak_realm" {
  metadata {
    name      = "keycloak-realm"
    namespace = "iam"
  }
  data = {
    "zt-realm.json" = templatefile("${path.module}/realm.json.tftpl", {
      app_host       = local.app_host
      client_secret  = random_password.this["oidc_client"].result
      alice_password = random_password.this["alice"].result
      bob_password   = random_password.this["bob"].result
    })
  }
}

# --- Edge TLS: self-signed, for the browser-facing hosts only ---

resource "tls_private_key" "edge" {
  algorithm   = "ECDSA"
  ecdsa_curve = "P256"
}

resource "tls_self_signed_cert" "edge" {
  private_key_pem       = tls_private_key.edge.private_key_pem
  dns_names             = [local.app_host, local.auth_host]
  validity_period_hours = 24 * 90
  allowed_uses          = ["digital_signature", "server_auth"]
  subject {
    common_name = local.app_host
  }
}

resource "kubernetes_secret_v1" "edge_tls" {
  metadata {
    name      = "zt-tls"
    namespace = "istio-ingress"
  }
  type = "kubernetes.io/tls"
  data = {
    "tls.crt" = tls_self_signed_cert.edge.cert_pem
    "tls.key" = tls_private_key.edge.private_key_pem
  }
}

# --- Everything else is plain YAML under k8s/ ---

resource "kubernetes_manifest" "k8s" {
  for_each = local.manifests
  manifest = each.value
  depends_on = [
    kubernetes_secret_v1.postgres,
    kubernetes_secret_v1.backend_db,
    kubernetes_secret_v1.frontend_oidc,
    kubernetes_secret_v1.keycloak_admin,
    kubernetes_secret_v1.keycloak_realm,
    kubernetes_secret_v1.edge_tls,
  ]
}

output "alice_password" {
  value     = random_password.this["alice"].result
  sensitive = true
}

output "bob_password" {
  value     = random_password.this["bob"].result
  sensitive = true
}
