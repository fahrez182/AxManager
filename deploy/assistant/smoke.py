#!/usr/bin/env python3
"""Check the real model endpoint without printing the API key or prompts."""
import argparse
import json
from pathlib import Path
import ssl
import sys
from time import monotonic
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, HTTPSHandler, Request, build_opener


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        # Never send the bearer credential to a redirect target.
        return None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_url", help="HTTPS origin, e.g. https://assistant.example.com")
    parser.add_argument("key_file", type=Path)
    parser.add_argument("--ca-file", help="Trust a specific CA for a local TLS test")
    args = parser.parse_args()
    origin = urlsplit(args.base_url)
    if (origin.scheme != "https" or not origin.hostname or
            origin.username is not None or origin.password is not None or
            origin.path not in ("", "/") or origin.query or origin.fragment):
        parser.error("base_url must be an HTTPS origin")
    token = args.key_file.read_text(encoding="ascii").strip()
    if len(token) != 64 or any(char not in "0123456789abcdef" for char in token):
        parser.error("key file must contain one 32-byte hex API key")
    tls = ssl.create_default_context(cafile=args.ca_file)
    opener = build_opener(HTTPSHandler(context=tls), NoRedirect())

    def request(path, *, token="", body=None):
        headers = {"Accept": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        if body is not None:
            headers["Content-Type"] = "application/json"
            body = json.dumps(body).encode("utf-8")
        req = Request(args.base_url.rstrip("/") + path, data=body, headers=headers)
        with opener.open(req, timeout=120) as response:
            data = response.read(1024 * 1024 + 1)
            if len(data) > 1024 * 1024:
                raise ValueError("Response exceeds AxManager's limit")
            return json.loads(data)

    def expect_status(path, status, **kwargs):
        try:
            request(path, **kwargs)
        except HTTPError as exc:
            with exc:
                if exc.code != status:
                    raise
            print(f"{path}: HTTP {status} as expected", flush=True)
            return
        raise ValueError(f"{path}: expected HTTP {status}")

    prompt = {
        "model": "qwen3-4b",
        "messages": [{"role": "user", "content": "پایتخت ایران کجاست؟ فقط نام شهر را به فارسی بنویس."}],
    }
    expect_status("/v1/models", 401)
    expect_status("/v1/chat/completions", 401, body=prompt)
    expect_status("/health", 404, token=token)
    models = request("/v1/models", token=token)
    if not any(item.get("id") == "qwen3-4b" for item in models["data"]):
        raise ValueError("qwen3-4b missing from model catalog")
    start = monotonic()
    reply = request("/v1/chat/completions", token=token, body=prompt)
    content = reply["choices"][0]["message"]["content"]
    if "تهران" not in content:
        raise ValueError("Unexpected answer to the Persian smoke prompt")
    print(f"Model discovery and Persian response passed in {monotonic() - start:.2f}s", flush=True)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, TypeError, KeyError, IndexError) as exc:
        sys.exit(f"Smoke test failed: {exc}")
