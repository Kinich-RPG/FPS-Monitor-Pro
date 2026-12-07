package com.kinich.legionoverlay;
interface ITelemetryService {
    String readTelemetry();
    void destroy() = 16777114;
}
