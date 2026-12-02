#!/usr/bin/env python3
"""Retrieve branch or exact PR evidence through Streamable HTTP MCP."""

import argparse
import json
import os
import urllib.request


class McpClient:
    def __init__(self, url, key):
        self.url = url
        self.headers = {
            "Accept": "application/json, text/event-stream",
            "Content-Type": "application/json",
            "X-API-Key": key,
        }
        initialized, response_headers = self.post("initialize", {
            "protocolVersion": "2025-03-26",
            "capabilities": {},
            "clientInfo": {"name": "context-example", "version": "1"},
        }, request_id=1)
        self.headers["MCP-Protocol-Version"] = initialized["protocolVersion"]
        session = response_headers.get("Mcp-Session-Id")
        if session:
            self.headers["Mcp-Session-Id"] = session
        self.post("notifications/initialized")

    def post(self, method, params=None, request_id=None):
        message = {"jsonrpc": "2.0", "method": method}
        if params is not None:
            message["params"] = params
        if request_id is not None:
            message["id"] = request_id
        request = urllib.request.Request(
            self.url, data=json.dumps(message).encode(), headers=self.headers, method="POST"
        )
        # Keep the API key scoped to the provided endpoint.
        opener = urllib.request.build_opener(NoRedirect())
        with opener.open(request, timeout=20) as response:
            if request_id is None:
                return None, response.headers
            if response.headers.get_content_type() == "text/event-stream":
                lines = []
                for raw in response:
                    line = raw.decode().rstrip("\r\n")
                    if line.startswith("data:"):
                        lines.append(line[5:].lstrip(" "))
                    elif not line and lines:
                        payload = json.loads("\n".join(lines))
                        if payload.get("id") == request_id:
                            break
                        lines.clear()
                else:
                    raise RuntimeError("MCP stream closed before returning the requested result")
            else:
                payload = json.load(response)
            result = payload.get("result", {})
            if "error" in payload or result.get("isError"):
                raise RuntimeError(json.dumps(payload, indent=2))
            return result, response.headers

    def tool(self, name, arguments):
        result, _ = self.post("tools/call", {"name": name, "arguments": arguments}, request_id=2)
        if "structuredContent" in result:
            return result["structuredContent"]
        return [item.get("text") for item in result.get("content", []) if item.get("type") == "text"]


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", default="http://localhost:8080/mcp")
    modes = parser.add_subparsers(dest="mode", required=True)

    writing = modes.add_parser("writing", help="Search the published default branch")
    writing.add_argument("repository")
    writing.add_argument("query")

    review = modes.add_parser("review", help="Compare already-indexed PR commits")
    review.add_argument("repository")
    review.add_argument("base_commit")
    review.add_argument("head_commit")

    args = parser.parse_args()
    key = os.environ.get("CCP_EXAMPLE_API_KEY")
    if not key:
        parser.error("set CCP_EXAMPLE_API_KEY for the selected MCP endpoint")
    client = McpClient(args.url, key)
    if args.mode == "writing":
        result = client.tool("search", {"repository": args.repository, "query": args.query})
    else:
        result = client.tool("pr_context", {
            "repository": args.repository, "baseCommit": args.base_commit, "headCommit": args.head_commit
        })
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
