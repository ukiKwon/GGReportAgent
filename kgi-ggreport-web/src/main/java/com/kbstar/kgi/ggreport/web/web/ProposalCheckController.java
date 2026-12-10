package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.service.ProposalCheckService;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;

@RestController
@RequestMapping("/proposal-check")
public class ProposalCheckController {

    private final ProposalCheckService proposals;
    private final MenuGuard guard;

    public ProposalCheckController(ProposalCheckService proposals, MenuGuard guard) {
        this.proposals = proposals;
        this.guard = guard;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(proposals.list(guard.requireActiveUser(request)));
    }

    @GetMapping("/{bidCaseId}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable String bidCaseId, HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(proposals.detail(guard.requireActiveUser(request), bidCaseId, Actor.of(request)));
    }

    @GetMapping("/{bidCaseId}/download")
    public ResponseEntity<InputStreamResource> download(@PathVariable String bidCaseId, @RequestParam String name,
                                                        HttpServletRequest request) {
        Path path = proposals.download(guard.requireActiveUser(request), bidCaseId, name, Actor.of(request));
        InputStreamResource file;
        try {
            file = new InputStreamResource(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS));
        } catch (NoSuchFileException e) {
            throw ApiException.notFound("proposal file not found");
        } catch (IOException e) {
            throw new ApiException(500, "proposal files unavailable");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .body(file);
    }
}
