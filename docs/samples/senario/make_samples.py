"""시나리오 시험용 가짜 샘플 파일 생성기 (표준 라이브러리만). 내용은 전부 가짜이며 개인정보 없음.
실행: python -I make_samples.py  → 이 폴더 아래 화면별 폴더에 pdf/docx/xlsx/hwpx 생성."""
import shutil, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SAMPLES = ROOT.parent


def pdf(path, title):
    content = ("BT /F1 14 Tf 50 750 Td (SAMPLE - TEST DATA ONLY: %s) Tj ET\n" % title).encode("ascii")
    objs = [b"<< /Type /Catalog /Pages 2 0 R >>", b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            b"<< /Length " + str(len(content)).encode() + b" >>\nstream\n" + content + b"endstream"]
    out = bytearray(b"%PDF-1.4\n"); offs = []
    for i, b in enumerate(objs, 1):
        offs.append(len(out)); out += ("%d 0 obj\n" % i).encode() + b + b"\nendobj\n"
    x = len(out); out += ("xref\n0 %d\n0000000000 65535 f \n" % (len(offs) + 1)).encode()
    for o in offs: out += ("%010d 00000 n \n" % o).encode()
    out += ("trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(offs) + 1, x)).encode()
    path.write_bytes(bytes(out))


def docx(path, title, body):
    w = 'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"'
    paras = "".join('<w:p><w:r><w:t>%s</w:t></w:r></w:p>' % t for t in [title] + body)
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("[Content_Types].xml", '<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>')
        z.writestr("_rels/.rels", '<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>')
        z.writestr("word/document.xml", '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document %s><w:body>%s</w:body></w:document>' % (w, paras))


def hwpx(path, title):
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("mimetype", "application/hwp+zip", zipfile.ZIP_STORED)
        z.writestr("version.xml", '<?xml version="1.0" encoding="UTF-8"?><hv:HCFVersion xmlns:hv="http://www.hancom.co.kr/hwpml/2011/version" targetApplication="WORDPROCESSOR" major="5" minor="1"/>')
        z.writestr("Contents/section0.xml", '<?xml version="1.0" encoding="UTF-8"?><hs:sec xmlns:hs="http://www.hancom.co.kr/hwpml/2011/section" xmlns:hp="http://www.hancom.co.kr/hwpml/2011/paragraph"><hp:p><hp:run><hp:t>%s</hp:t></hp:run></hp:p></hs:sec>' % title)


def put(folder, name, kind, title):
    d = ROOT / folder; d.mkdir(exist_ok=True)
    p = d / name
    if kind == "pdf": pdf(p, title)
    elif kind == "docx": docx(p, title, ["가짜 시험 자료입니다(실제 값 아님).", "시나리오 시험용"])
    elif kind == "hwpx": hwpx(p, title)
    print(p.relative_to(ROOT))


put("01_기관상세_2단계_입찰공고확인", "한국수치모델개발원_공고문_샘플.pdf", "pdf", "notice")
put("01_기관상세_2단계_입찰공고확인", "한국수치모델개발원_공고문_샘플.hwpx", "hwpx", "공고문 샘플")
d = ROOT / "02_기관상세_4단계_수익성분석"; d.mkdir(exist_ok=True)
shutil.copy(SAMPLES / "수익성분석표_샘플_가짜값.xlsx", d / "한국수치모델개발원_수익성분석표_샘플.xlsx"); print(d.name + "/한국수치모델개발원_수익성분석표_샘플.xlsx")
put("03_기관상세_RFP붙임서류", "RFP붙임서류_1_제안요청서.pdf", "pdf", "rfp attach 1")
put("03_기관상세_RFP붙임서류", "RFP붙임서류_2_평가기준표.docx", "docx", "RFP 붙임서류 2 평가기준표")
put("04_기관상세_5단계_금리승인", "금리승인_안건자료.pdf", "pdf", "rate agenda")
put("04_기관상세_5단계_금리승인", "금리승인_결과문서.pdf", "pdf", "rate result")
put("05_기관상세_6단계_출연금심의위원회", "출연금심의_안건자료.pdf", "pdf", "biz agenda")
put("05_기관상세_6단계_출연금심의위원회", "출연금심의_결과문서.pdf", "pdf", "biz result")
put("06_기관상세_7단계_이사회", "이사회_추가자료.docx", "docx", "이사회 추가자료")
put("06_기관상세_7단계_이사회", "이사회_결과문서.pdf", "pdf", "board result")
put("07_제안서품의", "제안서_품의서.docx", "docx", "제안서 품의서")
put("08_작업함_영업_제안서자료", "영업파트_제안서자료.pdf", "pdf", "sales part")
put("09_작업함_전산_제안서자료", "전산파트_제안서자료.pdf", "pdf", "it part")
put("10_작업함_디자이너_제안서최종본", "디자인_최종본.pdf", "pdf", "design final")
put("11_제안발표PT", "발표용_제안서.pdf", "pdf", "pt doc")
put("11_제안발표PT", "발표_스크립트.docx", "docx", "발표 스크립트")
put("12_협약_자료", "협약서_초안.pdf", "pdf", "agreement")
