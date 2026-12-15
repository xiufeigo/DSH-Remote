#!/usr/bin/env node
/** node scripts/uninstall.mjs [--profile <名称>] [--dry-run] */
import { runLifecycle } from "./lifecycle.mjs";

runLifecycle("uninstall");
