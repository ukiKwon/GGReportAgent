package com.kbstar.kgi.ggreport.web.config;
import org.junit.Test;
import static org.junit.Assert.*;
public class DemoTaskBoardSettingsTest {
 @Test public void 로컬만_허용한다(){
  for(String u:new String[]{"jdbc:h2:mem:test","jdbc:mysql://localhost:3306/demo","jdbc:mysql://127.0.0.1/demo","jdbc:mysql://[::1]:3306/demo","jdbc:mysql://localhost:3306/ggreportdb?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Seoul&useSSL=false&allowPublicKeyRetrieval=true"})assertTrue(u,DemoTaskBoardSettings.local("",u));
  for(String u:new String[]{"jdbc:oracle:thin:@localhost:1521/test","jdbc:mysql://ggreport-mysql/demo","jdbc:mysql://192.168.1.1/demo","jdbc:mysql://localhost.evil/demo","jdbc:mysql:replication://localhost,remote/demo","jdbc:mysql://localhost,remote/demo","jdbc:h2:file:/tmp/demo","jdbc:mysql://user@localhost/demo","jdbc:mysql://localhost/demo?socketFactory=custom","jdbc:h2:mem:test;INIT=RUNSCRIPT FROM other","jdbc:mysql://%6cocalhost/demo","jdbc:mysql://localhost:0/demo","jdbc:mysql://localhost:65536/demo","jdbc:mysql://localhost:/demo","jdbc:mysql://localhost/demo?useSSL=true&useSSL=false","jdbc:mysql://localhost/demo?characterEncoding=UTF%2D8","jdbc:mysql://localhost/demo?propertiesTransform=x","jdbc:mysql://localhost/demo?useUnicode=maybe"})assertFalse(u,DemoTaskBoardSettings.local("",u));
  assertFalse(DemoTaskBoardSettings.local("jdbc/demo","jdbc:mysql://localhost/demo"));
 }
 @Test public void 꺼짐은_설정이_없어도_통과한다(){DemoTaskBoardSettings.validate(false,"","","jdbc:oracle:thin:@prod");assertFalse(new DemoTaskBoardSettings().isEnabled());}
 @Test(expected=IllegalStateException.class) public void 켜짐에_사번이_없으면_거부한다(){DemoTaskBoardSettings.validate(true,"","","jdbc:h2:mem:test");}
 @Test(expected=IllegalStateException.class) public void 켜짐에_원격DB면_거부한다(){DemoTaskBoardSettings.validate(true,"1655734","","jdbc:mysql://remote/demo");}
}
