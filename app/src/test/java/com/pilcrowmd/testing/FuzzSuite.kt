// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.testing

/**
 * JUnit category for the long renderer fuzz run (100,000+ generated inputs, tens of minutes).
 *
 * Too slow for the PR gate, so `testDebugUnitTest` excludes it and `testFuzzDebug` runs only it, in a
 * JVM of its own; `.github/workflows/fuzz.yml` runs that task nightly and on demand. The gate keeps a
 * small fixed-seed slice of the same generator (`RendererFuzzSliceTest`), so the harness itself can
 * never rot unnoticed between nightly runs.
 */
interface FuzzSuite
