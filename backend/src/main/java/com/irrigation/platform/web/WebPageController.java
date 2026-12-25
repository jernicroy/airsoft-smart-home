package com.irrigation.platform.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WebPageController {

    @GetMapping({
            "/devices",
            "/devices/{deviceId}/overview",
            "/devices/{deviceId}/water-now",
            "/devices/{deviceId}/schedules",
            "/devices/{deviceId}/activity"
    })
    public String serveDashboard() {
        return "forward:/index.html";
    }
}
