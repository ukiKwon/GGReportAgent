package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.BankContract;
import com.kbstar.kgi.ggreport.web.domain.TermCycleInst;
import com.kbstar.kgi.ggreport.web.domain.TermCycleRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.RowBounds;

import java.util.List;

/** INST_TERM_CYCLE(106) + 039 회차 읽기. INSERT 만 — UPDATE·DELETE 문장은 일부러 없다. */
@Mapper
public interface TermCycleMapper {
    TermCycleInst lockInstitution(@Param("institutionId") String institutionId);   // FOR UPDATE
    TermCycleInst selectInstitution(@Param("institutionId") String institutionId);
    List<TermCycleInst> selectTermsAll();
    TermCycleRow selectLatest(@Param("institutionId") String institutionId);
    List<TermCycleRow> selectHistory(@Param("institutionId") String institutionId, RowBounds rb);
    List<TermCycleRow> selectManualAll();
    List<BankContract> selectLines(@Param("institutionId") String institutionId);
    List<BankContract> selectLinesAll(RowBounds rb);
    int insertRow(TermCycleRow row);
}
