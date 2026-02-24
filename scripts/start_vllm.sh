#!/usr/bin/env bash
# ============================================================
# start_vllm.sh — Start vLLM server for MedGemma (non-Docker)
# ============================================================
set -euo pipefail

# ── Configuration ───────────────────────────────────────────
MODEL="${MEDGEMMA_MODEL:-google/medgemma-1.5-4b-it}"
SERVED_NAME="${MEDGEMMA_SERVED_NAME:-medgemma-1.5-4b-it}"
HOST="${VLLM_HOST:-0.0.0.0}"
PORT="${VLLM_PORT:-8888}"
MAX_MODEL_LEN="${VLLM_MAX_MODEL_LEN:-8192}"
GPU_UTIL="${VLLM_GPU_UTIL:-0.92}"
VENV_DIR="${VENV_DIR:-./backend/.venv}"

# ── Colors ──────────────────────────────────────────────────
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

log_info()  { echo -e "${BLUE}[INFO]${NC}  $*"; }
log_ok()    { echo -e "${GREEN}[OK]${NC}    $*"; }
log_warn()  { echo -e "${YELLOW}[WARN]${NC}  $*"; }
log_error() { echo -e "${RED}[ERROR]${NC} $*"; }

# ── Step 1: Check GPU availability ─────────────────────────
log_info "Checking GPU availability..."
if ! command -v nvidia-smi &>/dev/null; then
    log_error "nvidia-smi not found. NVIDIA GPU drivers are required."
    exit 1
fi

GPU_INFO=$(nvidia-smi --query-gpu=name,memory.total --format=csv,noheader 2>/dev/null)
if [ -z "$GPU_INFO" ]; then
    log_error "No NVIDIA GPUs detected."
    exit 1
fi

log_ok "GPU(s) detected:"
echo "$GPU_INFO" | while IFS= read -r line; do
    echo "       → $line"
done

# Check total VRAM for model recommendations
TOTAL_VRAM_MB=$(nvidia-smi --query-gpu=memory.total --format=csv,noheader,nounits | awk '{s+=$1} END {print s}')
TOTAL_VRAM_GB=$((TOTAL_VRAM_MB / 1024))
log_info "Total VRAM: ${TOTAL_VRAM_GB} GB"

if [[ "$MODEL" == *"27b"* ]] && [ "$TOTAL_VRAM_GB" -lt 70 ]; then
    log_warn "MedGemma 27B needs ~80 GB VRAM. You have ${TOTAL_VRAM_GB} GB."
    log_warn "Consider using MedGemma 4B: export MEDGEMMA_MODEL=google/medgemma-1.5-4b-it"
    read -p "Continue anyway? [y/N] " -r
    echo
    [[ ! $REPLY =~ ^[Yy]$ ]] && exit 1
fi

# ── Step 2: Check HF_TOKEN ─────────────────────────────────
if [ -z "${HF_TOKEN:-}" ] && [ -z "${HUGGING_FACE_HUB_TOKEN:-}" ]; then
    log_error "HF_TOKEN or HUGGING_FACE_HUB_TOKEN must be set."
    log_info "Get your token at: https://huggingface.co/settings/tokens"
    exit 1
fi
export HUGGING_FACE_HUB_TOKEN="${HF_TOKEN:-${HUGGING_FACE_HUB_TOKEN}}"
log_ok "Hugging Face token configured."

# ── Step 3: Activate virtual environment ───────────────────
if [ -d "$VENV_DIR" ]; then
    log_info "Activating virtual environment: $VENV_DIR"
    source "$VENV_DIR/bin/activate"
    log_ok "Virtual environment activated."
else
    log_warn "No venv found at $VENV_DIR — using system Python."
fi

# Check vllm is installed
if ! python -c "import vllm" &>/dev/null; then
    log_error "vLLM not installed. Run: pip install vllm"
    exit 1
fi
log_ok "vLLM is installed: $(python -c 'import vllm; print(vllm.__version__)')"

# ── Step 4: Start vLLM ─────────────────────────────────────
log_info "Starting vLLM server..."
log_info "  Model:         $MODEL"
log_info "  Served as:     $SERVED_NAME"
log_info "  Endpoint:      http://${HOST}:${PORT}"
log_info "  Max model len: $MAX_MODEL_LEN"
log_info "  GPU mem util:  $GPU_UTIL"

python -m vllm.entrypoints.openai.api_server \
    --model "$MODEL" \
    --served-model-name "$SERVED_NAME" \
    --host "$HOST" \
    --port "$PORT" \
    --max-model-len "$MAX_MODEL_LEN" \
    --gpu-memory-utilization "$GPU_UTIL" \
    --enable-chunked-prefill \
    --disable-log-requests \
    --trust-remote-code &

VLLM_PID=$!
log_info "vLLM process started (PID: $VLLM_PID)"

# ── Step 5: Health check loop ──────────────────────────────
MAX_ATTEMPTS=60
POLL_INTERVAL=5

log_info "Waiting for vLLM to become healthy..."
for i in $(seq 1 $MAX_ATTEMPTS); do
    if curl -sf "http://localhost:${PORT}/health" >/dev/null 2>&1; then
        log_ok "vLLM is healthy! (attempt $i/${MAX_ATTEMPTS})"
        log_ok "OpenAI-compatible API ready at: http://localhost:${PORT}/v1"
        log_info "To test: curl http://localhost:${PORT}/v1/models"

        # Wait for vLLM process
        wait $VLLM_PID
        exit 0
    fi

    # Check if process is still running
    if ! kill -0 $VLLM_PID 2>/dev/null; then
        log_error "vLLM process exited unexpectedly."
        exit 1
    fi

    echo -ne "\r       Waiting... ($i/${MAX_ATTEMPTS}) [$((i * POLL_INTERVAL))s elapsed]"
    sleep $POLL_INTERVAL
done

echo
log_error "vLLM did not become healthy after $((MAX_ATTEMPTS * POLL_INTERVAL))s."
log_error "Check logs above for errors."
kill $VLLM_PID 2>/dev/null || true
exit 1
