package com.example.springeventsample.controller;

import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.service.ApplicationFormService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/applications")
@RequiredArgsConstructor
public class ApplicationFormController {

    private final ApplicationFormService applicationFormService;

    @PostMapping
    public ApplicationFormResponseDto apply() {
        return applicationFormService.apply();
    }
}
