# Stage 1: namespaces and the Istio control plane.
# Separate from stage 2 because kubernetes_manifest needs the Istio CRDs to exist at plan time.

terraform {
  required_version = ">= 1.10"
  required_providers {
    helm       = { source = "hashicorp/helm", version = "~> 3.3" }
    kubernetes = { source = "hashicorp/kubernetes", version = "~> 3.6" }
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

provider "helm" {
  kubernetes = {
    config_path    = "~/.kube/config"
    config_context = var.kube_context
  }
}

locals {
  istio_repo    = "https://blob.istio.io/istio-release/charts"
  istio_version = "1.31.1"
}

resource "kubernetes_namespace_v1" "istio" {
  for_each = toset(["istio-system", "istio-ingress"])
  metadata {
    name = each.key
  }
}

# Workload namespaces: every pod gets a sidecar (identity + mTLS) and must pass Pod Security "restricted".
resource "kubernetes_namespace_v1" "workload" {
  for_each = toset(["iam", "apps", "data"])
  metadata {
    name = each.key
    labels = {
      "istio-injection"                    = "enabled"
      "pod-security.kubernetes.io/enforce" = "restricted"
    }
  }
}

resource "helm_release" "base" {
  name       = "istio-base"
  repository = local.istio_repo
  chart      = "base"
  version    = local.istio_version
  namespace  = "istio-system"
  depends_on = [kubernetes_namespace_v1.istio]
}

# Istio CNI sets up traffic redirection on the node, so pods need no privileged init container
# and can run under Pod Security "restricted".
resource "helm_release" "cni" {
  name       = "istio-cni"
  repository = local.istio_repo
  chart      = "cni"
  version    = local.istio_version
  namespace  = "istio-system"
  values     = [yamlencode({ global = { platform = "minikube" } })]
  depends_on = [helm_release.base]
}

resource "helm_release" "istiod" {
  name       = "istiod"
  repository = local.istio_repo
  chart      = "istiod"
  version    = local.istio_version
  namespace  = "istio-system"
  values = [yamlencode({
    global = { platform = "minikube" }
    cni    = { enabled = true }
    # Sidecars fetch Keycloak's JWKS themselves, over mTLS.
    env = { PILOT_JWT_ENABLE_REMOTE_JWKS = "envoy" }
    # Every proxy logs every request, allowed or denied.
    meshConfig = {
      accessLogFile     = "/dev/stdout"
      accessLogEncoding = "JSON"
      # Apps start only once their proxy (identity + mTLS) is ready.
      defaultConfig = { holdApplicationUntilProxyStarts = true }
    }
  })]
  depends_on = [helm_release.cni]
}

# Pods labelled app=istio-ingress, istio=ingress; ServiceAccount istio-ingress.
resource "helm_release" "gateway" {
  name       = "istio-ingress"
  repository = local.istio_repo
  chart      = "gateway"
  version    = local.istio_version
  namespace  = "istio-ingress"
  wait       = false
  depends_on = [helm_release.istiod]
}
