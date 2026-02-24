#!/usr/bin/env python3
"""
test_medgemma.py — Verify MedGemma vLLM endpoint is working.

Tests both streaming and non-streaming completions, then prints
token throughput statistics.

Usage:
    python scripts/test_medgemma.py
    python scripts/test_medgemma.py --base-url http://localhost:8888/v1
"""

from __future__ import annotations

import argparse
import sys
import time

from openai import OpenAI

# ── Configuration ───────────────────────────────────────────

DEFAULT_BASE_URL = "http://localhost:8888/v1"
DEFAULT_MODEL = "medgemma-27b"
TEST_QUESTION = "What is the first-line treatment for hypertension?"

# ── ANSI colors ─────────────────────────────────────────────

GREEN = "\033[92m"
CYAN = "\033[96m"
YELLOW = "\033[93m"
RED = "\033[91m"
BOLD = "\033[1m"
RESET = "\033[0m"


def print_header(text: str) -> None:
    print(f"\n{BOLD}{CYAN}{'═' * 60}{RESET}")
    print(f"{BOLD}{CYAN}  {text}{RESET}")
    print(f"{BOLD}{CYAN}{'═' * 60}{RESET}\n")


def print_stat(label: str, value: str) -> None:
    print(f"  {YELLOW}{label:<25}{RESET} {value}")


def test_model_listing(client: OpenAI) -> bool:
    """Test /v1/models endpoint."""
    print_header("Test 1: Model Listing (/v1/models)")
    try:
        models = client.models.list()
        model_list = list(models)
        if not model_list:
            print(f"  {RED}✗ No models found.{RESET}")
            return False

        for m in model_list:
            print(f"  {GREEN}✓{RESET} Model: {BOLD}{m.id}{RESET}")
            print(f"    Owner: {m.owned_by}")
        return True
    except Exception as e:
        print(f"  {RED}✗ Failed: {e}{RESET}")
        return False


def test_non_streaming(client: OpenAI, model: str) -> bool:
    """Test non-streaming chat completion."""
    print_header("Test 2: Non-Streaming Completion")
    print(f"  {CYAN}Question:{RESET} {TEST_QUESTION}\n")

    try:
        start = time.perf_counter()
        response = client.chat.completions.create(
            model=model,
            messages=[
                {
                    "role": "system",
                    "content": "You are a medical AI assistant. Provide concise, evidence-based answers.",
                },
                {"role": "user", "content": TEST_QUESTION},
            ],
            temperature=0.3,
            max_tokens=512,
            stream=False,
        )
        elapsed = time.perf_counter() - start

        content = response.choices[0].message.content or ""
        usage = response.usage

        print(f"  {GREEN}✓ Response received{RESET}\n")
        print(f"  {BOLD}Answer:{RESET}")
        for line in content.split("\n"):
            print(f"    {line}")

        print(f"\n  {BOLD}Usage Statistics:{RESET}")
        if usage:
            prompt_tokens = usage.prompt_tokens
            completion_tokens = usage.completion_tokens
            total_tokens = usage.total_tokens
            print_stat("Prompt tokens:", str(prompt_tokens))
            print_stat("Completion tokens:", str(completion_tokens))
            print_stat("Total tokens:", str(total_tokens))
            print_stat("Latency:", f"{elapsed:.2f}s")
            if completion_tokens > 0:
                tps = completion_tokens / elapsed
                print_stat("Throughput:", f"{tps:.1f} tokens/sec")
                print_stat("Time to first token:", f"{elapsed:.2f}s (non-streaming)")
        return True

    except Exception as e:
        print(f"  {RED}✗ Failed: {e}{RESET}")
        return False


def test_streaming(client: OpenAI, model: str) -> bool:
    """Test streaming chat completion and measure throughput."""
    print_header("Test 3: Streaming Completion")
    print(f"  {CYAN}Question:{RESET} {TEST_QUESTION}\n")

    try:
        start = time.perf_counter()
        ttft: float | None = None
        token_count = 0
        full_response = ""

        stream = client.chat.completions.create(
            model=model,
            messages=[
                {
                    "role": "system",
                    "content": "You are a medical AI assistant. Provide concise, evidence-based answers.",
                },
                {"role": "user", "content": TEST_QUESTION},
            ],
            temperature=0.3,
            max_tokens=512,
            stream=True,
        )

        print(f"  {BOLD}Streamed Answer:{RESET}")
        sys.stdout.write("    ")

        for chunk in stream:
            if chunk.choices and chunk.choices[0].delta.content:
                token_text = chunk.choices[0].delta.content
                if ttft is None:
                    ttft = time.perf_counter() - start

                token_count += 1
                full_response += token_text
                sys.stdout.write(token_text)
                sys.stdout.flush()

        elapsed = time.perf_counter() - start
        print()  # newline after streamed output

        print(f"\n  {GREEN}✓ Stream completed{RESET}")
        print(f"\n  {BOLD}Streaming Statistics:{RESET}")
        print_stat("Total chunks:", str(token_count))
        print_stat("Total time:", f"{elapsed:.2f}s")
        if ttft is not None:
            print_stat("Time to first token:", f"{ttft * 1000:.0f}ms")
        if token_count > 0 and elapsed > 0:
            tps = token_count / elapsed
            print_stat("Throughput:", f"{tps:.1f} tokens/sec")
        print_stat("Response length:", f"{len(full_response)} chars")
        return True

    except Exception as e:
        print(f"  {RED}✗ Failed: {e}{RESET}")
        return False


def main() -> None:
    parser = argparse.ArgumentParser(description="Test MedGemma vLLM endpoint")
    parser.add_argument(
        "--base-url",
        default=DEFAULT_BASE_URL,
        help=f"vLLM base URL (default: {DEFAULT_BASE_URL})",
    )
    parser.add_argument(
        "--model",
        default=DEFAULT_MODEL,
        help=f"Model name (default: {DEFAULT_MODEL})",
    )
    args = parser.parse_args()

    print_header("MedGemma vLLM Endpoint Test")
    print(f"  {CYAN}Base URL:{RESET}  {args.base_url}")
    print(f"  {CYAN}Model:{RESET}     {args.model}")

    client = OpenAI(
        base_url=args.base_url,
        api_key="EMPTY",  # vLLM doesn't need a real key
    )

    results: dict[str, bool] = {}

    # Run tests
    results["Model Listing"] = test_model_listing(client)
    results["Non-Streaming"] = test_non_streaming(client, args.model)
    results["Streaming"] = test_streaming(client, args.model)

    # Summary
    print_header("Test Summary")
    all_passed = True
    for name, passed in results.items():
        icon = f"{GREEN}✓ PASS{RESET}" if passed else f"{RED}✗ FAIL{RESET}"
        print(f"  {icon}  {name}")
        if not passed:
            all_passed = False

    print()
    if all_passed:
        print(f"  {GREEN}{BOLD}All tests passed! MedGemma is ready.{RESET}")
    else:
        print(f"  {RED}{BOLD}Some tests failed. Check the output above.{RESET}")
        sys.exit(1)


if __name__ == "__main__":
    main()
