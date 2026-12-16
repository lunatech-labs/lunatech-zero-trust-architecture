PROFILE ?= zt
DRIVER  ?= docker

TF_VARS = -var kube_context=$(PROFILE)

.PHONY: up cluster images platform workloads tunnel down

up: cluster images platform workloads

# Docker runtime inside the node: Istio CNI's minikube profile expects its netns path.
cluster:
	minikube start -p $(PROFILE) --driver=$(DRIVER) --container-runtime=docker --cni=calico --cpus=4 --memory=8g
ifeq ($(DRIVER),podman)
	./scripts/podman-dns.sh $(PROFILE)
endif

images:
	minikube -p $(PROFILE) image build -t zt/backend:dev backend
	minikube -p $(PROFILE) image build -t zt/frontend:dev frontend

platform:
	terraform -chdir=terraform/platform init -input=false
	terraform -chdir=terraform/platform apply -auto-approve $(TF_VARS)

workloads:
	terraform -chdir=terraform/workloads init -input=false
	terraform -chdir=terraform/workloads apply -auto-approve $(TF_VARS)

# Exposes the Istio gateway on 127.0.0.1:80/443 (asks for sudo on macOS). Keep it running.
tunnel:
	minikube -p $(PROFILE) tunnel

down:
	minikube delete -p $(PROFILE)
