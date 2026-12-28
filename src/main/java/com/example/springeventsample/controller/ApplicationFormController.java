package com.example.springeventsample.controller;

import com.example.springeventsample.dto.ApplicationFormDetailResponseDto;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.service.ApplicationFormService;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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

    @GetMapping("/{applicationId}")
    public ApplicationFormDetailResponseDto get(@PathVariable @NotNull final Long applicationId) {
        return applicationFormService.get(applicationId);
    }

    @PostMapping("/{applicationId}/cancel")
    public ApplicationFormResponseDto cancel(@PathVariable @NotNull final Long applicationId) {
        return applicationFormService.cancel(applicationId);
    }
}
