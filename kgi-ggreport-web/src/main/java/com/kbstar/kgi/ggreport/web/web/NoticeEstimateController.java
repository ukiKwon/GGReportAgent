package com.kbstar.kgi.ggreport.web.web;
import com.kbstar.kgi.ggreport.web.domain.NoticeObservation;
import com.kbstar.kgi.ggreport.web.service.NoticeEstimateService;
import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
@RestController public class NoticeEstimateController {
 private final NoticeEstimateService estimates;private final MenuGuard guard;private final AdminGuard admin;
 public NoticeEstimateController(NoticeEstimateService estimates,MenuGuard guard,AdminGuard admin){this.estimates=estimates;this.guard=guard;this.admin=admin;}
 @GetMapping("/notice-estimates") public Map<String,Object> get(HttpServletRequest req,javax.servlet.http.HttpServletResponse res){res.setHeader("Cache-Control","no-store");guard.require(req,"map");return estimates.summary(false);}
 @PostMapping("/notice-estimates/refresh") public Map<String,Object> refresh(HttpServletRequest req,javax.servlet.http.HttpServletResponse res){res.setHeader("Cache-Control","no-store");guard.require(req,"map");req.setAttribute(AccessLogInterceptor.DETAIL,"notice-estimate refresh");return estimates.summary(true);}
 @PostMapping("/sysadmin/notice-observations") public Map<String,Object> observe(@RequestBody NoticeObservation row,HttpServletRequest req,javax.servlet.http.HttpServletResponse res){res.setHeader("Cache-Control","no-store");Actor a=admin.require(req);estimates.observe(row,a.getEmpNo());req.setAttribute(AccessLogInterceptor.DETAIL,"notice-observation create");return java.util.Collections.<String,Object>singletonMap("created",true);}
}
