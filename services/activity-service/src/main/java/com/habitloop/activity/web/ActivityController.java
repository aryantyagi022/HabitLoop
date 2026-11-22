package com.habitloop.activity.web;

import com.habitloop.activity.service.ActivityService;
import com.habitloop.activity.web.Dtos.*;
import com.habitloop.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/activities")
@Tag(name = "Activities", description = "Habit setup, schedule rules and daily logs")
public class ActivityController {
    private final ActivityService service;

    public ActivityController(ActivityService service) {
        this.service = service;
    }

    @GetMapping
    public List<ActivityDto> list() { return service.list(CurrentUser.get()); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ActivityDto create(@Valid @RequestBody ActivityRequest req) { return service.create(CurrentUser.get(), req); }

    @GetMapping("/today")
    @Operation(summary = "Dashboard view: each activity, whether it is due today and today's log")
    public List<TodayItem> today() { return service.today(CurrentUser.get()); }

    @GetMapping("/{id}")
    public ActivityDto get(@PathVariable UUID id) { return service.get(CurrentUser.get(), id); }

    @PutMapping("/{id}")
    public ActivityDto update(@PathVariable UUID id, @Valid @RequestBody ActivityRequest req) {
        return service.update(CurrentUser.get(), id, req);
    }

    @PutMapping("/{id}/schedule")
    @Operation(summary = "Change schedule rules (used when accepting a recommendation)")
    public ActivityDto schedule(@PathVariable UUID id, @Valid @RequestBody ScheduleRequest req) {
        return service.updateSchedule(CurrentUser.get(), id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.delete(CurrentUser.get(), id); }

    @PostMapping("/{id}/logs")
    @Operation(summary = "Mark a day DONE / PARTIAL / MISSED (defaults to today in the activity's timezone)")
    public LogDto log(@PathVariable UUID id, @Valid @RequestBody LogRequest req) {
        return service.logManual(CurrentUser.get(), id, req);
    }

    @GetMapping("/{id}/logs")
    public List<LogDto> logs(@PathVariable UUID id,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.logs(CurrentUser.get(), id, from, to);
    }
}
