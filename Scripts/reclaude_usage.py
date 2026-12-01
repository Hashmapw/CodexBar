#!/usr/bin/env python3
"""Expose the current ReClaude quota cache as a read-only claude-swap v1 list."""
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path


def window(percent, reset):
    if type(percent) not in (int, float) or not 0 <= percent <= 100:
        return None
    result = {"pct": percent}
    if isinstance(reset, str):
        try:
            if reset.endswith("Z"):
                reset = reset[:-1] + "+00:00"
            date = datetime.fromisoformat(reset)
            if date.tzinfo is not None:
                result["resetsAt"] = date.astimezone(timezone.utc).isoformat()
        except (OverflowError, ValueError):
            pass
    return result


def quota_windows(usage):
    if not isinstance(usage, dict):
        return {}
    result = {}
    limits = usage.get("limits")
    for limit in limits if isinstance(limits, list) else []:
        if not isinstance(limit, dict):
            continue
        value = window(limit.get("percent"), limit.get("resets_at"))
        if value is None:
            continue
        kind = limit.get("kind")
        if kind == "session":
            result["fiveHour"] = value
        elif kind == "weekly_all":
            result["sevenDay"] = value
        elif kind == "weekly_scoped":
            scope = limit.get("scope")
            model = scope.get("model") if isinstance(scope, dict) else None
            name = model.get("display_name") if isinstance(model, dict) else None
            if isinstance(name, str) and name.strip():
                result.setdefault("scoped", []).append({"name": name.strip(), **value})
    for key, field in (("five_hour", "fiveHour"), ("seven_day", "sevenDay")):
        legacy = usage.get(key)
        if field not in result and isinstance(legacy, dict):
            value = window(legacy.get("utilization"), legacy.get("resets_at"))
            if value is not None:
                result[field] = value
    return result


def current_account(root):
    try:
        value = (root / "current").read_text().strip()
    except (OSError, UnicodeError):
        return None
    if re.fullmatch(r"[1-9][0-9]{0,18}", value) and int(value) <= 2**63 - 1:
        return value
    return None


def account_row(root, binding, now):
    row = {"number": int(binding), "active": True, "alias": "ReClaude", "usageStatus": "unavailable"}
    try:
        cache = json.loads((root / "accounts" / binding / "usage.json").read_bytes())
    except (OSError, ValueError):
        return row
    if not isinstance(cache, dict) or cache.get("version") != 1 or cache.get("available") is not True:
        return row
    if "device_id" in cache and str(cache["device_id"]) != binding:
        return row
    measured = cache.get("usage_updated_at_ms", cache.get("fetched_at_ms"))
    if type(measured) is not int or not 0 < measured <= now.timestamp() * 1000:
        return row
    usage = quota_windows(cache.get("usage"))
    if usage:
        stamp = datetime.fromtimestamp(measured / 1000, timezone.utc).isoformat()
        if now.timestamp() - measured / 1000 <= 900:
            row.update(usageStatus="ok", usage=usage, usageFetchedAt=stamp)
        else:
            row.update(lastGoodUsage=usage, lastGoodFetchedAt=stamp)
    return row


def account_list(root, now):
    result = {"schemaVersion": 1, "supportsAccountSwitching": False, "activeAccountNumber": None, "accounts": []}
    # ReClaude can replace the current binding while its cache is being read.
    for _ in range(2):
        binding = current_account(root)
        if binding is None:
            break
        row = account_row(root, binding, now)
        if current_account(root) == binding:
            result.update(activeAccountNumber=int(binding), accounts=[row])
            break
    return result


if __name__ == "__main__":
    if sys.argv[1:] == ["--version"]:
        print("ReClaude quota adapter 1.0")
    elif sys.argv[1:] == ["--list", "--json"]:
        print(json.dumps(account_list(Path.home() / ".rec/claude", datetime.now(timezone.utc)), allow_nan=False))
    else:
        sys.exit(2)
