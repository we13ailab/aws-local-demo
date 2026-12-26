package dev.we13ailab.flashsale.demo;

import java.util.List;

public record DemoActionResult(boolean ok, String message, List<DemoStep> steps, Object data) {}
