package com.kinich.legionoverlay;

interface ITelemetryService {
    String readTelemetry() = 1;
    void destroy() = 16777114;
}
