const {test, afterEach} = require('node:test');
const assert = require('node:assert/strict');
const L = require('../js/logic.js');
const S = require('../js/serverdata.js');
const IE = require('../js/instedit.js');
afterEach(() => L.clearNoticeEstimates());
const rec = {institutionId:'i', name:'예시', lastBid:'2022-01-01', term:4};
test('first persisted estimate controls elapsed days while next remains reference', () => {
 L.setNoticeEstimates([{institution_id:'i',first_date:'2026-01-01',next_date:'2027-01-01',persisted:true}],false);
 const e=L.effectiveBid(rec);
 assert.equal(e.date,'2026-01-01'); assert.equal(e.forecast.next_date,'2027-01-01');
 assert.equal(L.daysUntil(e.date,new Date('2026-02-01T00:00:00')),-31);
 assert.equal(L.effectiveBid({...rec,contractEnd:'2028-01-01',confirmed:true}).date,'2028-01-01');
});
test('manual date and TBD retain priority; API failure cannot create local replacement', () => {
 L.setNoticeEstimates([],true);
 assert.equal(L.effectiveBid(rec).unavailable,true);
 const snap={byId:{i:{notice_start_date:'2026-03-01'}},today:'2026-02-01'};
 assert.equal(L.effectiveBid(rec,snap).date,'2026-03-01');
 snap.byId.i.notice_start_tbd=true;
 assert.equal(L.effectiveBid(rec,snap).tbd,true);
 L.clearNoticeEstimates(); assert.equal(L.effectiveBid(rec).date,'2026-01-01');
});
test('read-only unpersisted estimate does not become first date', () => {
 L.setNoticeEstimates([{institution_id:'i',first_date:'2026-01-01',persisted:false}],false);
 assert.equal(L.effectiveBid(rec).date,null);
});
test('expiry edits are explicit server fields and legacy overlay is not published', () => {
 assert.equal(S.mapServerRow({contract_expiry:null}).contractExpiry,null);
 assert.deepEqual(IE.basicPatch({contractExpiry:'2028-12-31'},{contractExpiry:'2028-12-31'}),{});
 assert.equal(IE.basicPatch({contractExpiry:'2028-12-31'},{contractExpiry:'2029-12-31'}).contract_expiry,'2029-12-31');
 assert.equal(S.toServerRow({_forecast:{first_date:'2026-01-01'}})._forecast,undefined);
});
test('forecast tooltip escapes metadata; next estimate is an isolated reference', () => {
 const D=require('../js/dashboard.js');
 L.setNoticeEstimates([{institution_id:'i',first_date:'2026-01-01',next_date:'2027-01-01',persisted:true,method:'SELF',institution_count:5,bundle_count:2,insufficient_reason:'<unsafe>'}],false);
 assert.match(D.estimateTag(rec,'forecast'),/AI 추정/);
 assert.match(D.estimateTag(rec,'forecast'),/&lt;unsafe&gt;/);
 assert.match(D.nextEstimateHtml(rec,'forecast'),/다음 추정 2027-01-01 · 참고/);
 assert.equal(D.nextEstimateHtml(rec,'record'),'');
 assert.equal(L.effectiveBid(rec).date,'2026-01-01');
});

test('explicit unconfirmed master and latest-bid dates precede online forecast', () => {
 L.setNoticeEstimates([{institution_id:'i',first_date:'2026-01-01',persisted:true}],false);
 for (const r of [{...rec,contractEnd:'2028-01-01',confirmed:false},{...rec,contractEnd:'2029-01-01',confirmed:false,_bid:false}]) {
  assert.equal(L.effectiveBid(r).date,r.contractEnd);
  assert.equal(L.effectiveBid(r).basis,'notice');
 }
});

test('known missing context is insufficient evidence, while refresh required is unavailable', () => {
 L.setNoticeEstimates([{institution_id:'i',persisted:false,first_date:null,insufficient_reason:'CURRENT_EXPIRY_MISSING'}],false);
 assert.equal(L.effectiveBid(rec).unavailable,false);
 assert.equal(L.noticeEstimateMissingLabel(rec),'추정 근거 부족 · 약정 만료일 미확인');
 L.setNoticeEstimates([{institution_id:'i',persisted:false,insufficient_reason:'REFRESH_REQUIRED'}],false);
 assert.equal(L.effectiveBid(rec).unavailable,true);
});
test('next estimate tooltip uses refreshed metadata independently of first snapshot', () => {
 const D=require('../js/dashboard.js');
 L.setNoticeEstimates([{institution_id:'i',persisted:true,first_date:'2026-01-01',next_date:'2027-01-01',
  method:'SELF',institution_count:1,next_method:'PEER_CYCLE',next_institution_count:8,next_bundle_count:4,
  next_observation_count:9,next_range_start:'2026-12-01',next_range_end:'2027-02-01'}],false);
 const h=D.nextEstimateHtml(rec,'forecast');
 assert.match(h,/같은 분류·협약 주기 기관/); assert.match(h,/기관 8곳/);
 assert.match(h,/범위 2026-12-01~2027-02-01/); assert.doesNotMatch(h,/기관 1곳/);
});

test('authoritative server null removes bundled date before canonical forecast, absent field preserves it', () => {
 const bundled={name:'예시',type:'지자체',region:'11',contractEnd:'2028-01-01'};
 const row={institution_id:'i',name_ko:'예시',type:'지자체',region_code:'11',contract_end:null};
 const merged=S.mergeUnion([bundled],[row]);
 assert.equal(merged[0].contractEnd,null);
 L.setNoticeEstimates([{institution_id:'i',first_date:'2026-01-01',persisted:true}],false);
 assert.equal(L.effectiveBid(merged[0]).date,'2026-01-01');
 const old={...row};delete old.contract_end;
 assert.equal(S.mergeUnion([bundled],[old])[0].contractEnd,'2028-01-01');
 L.clearNoticeEstimates();assert.equal(L.effectiveBid(bundled).date,'2028-01-01');
});
