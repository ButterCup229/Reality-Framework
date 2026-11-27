"""Single-observer opt-in JFR causal analysis; counts and waits are never added as wall time."""
from pathlib import Path
import argparse, csv, json, statistics, bisect
from collections import Counter, defaultdict

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("run", type=Path)
parser.add_argument("--trial", type=int, help="Zero-based switch in a multi-switch recording")
args = parser.parse_args()
run = output = args.run
def csvrows(name):
    with (run/name).open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))
points=csvrows('flow-points.csv');ticks=csvrows('flow-ticks.csv')
for p in points:
    p['time']=float(p['epoch_ms']);p['id']=int(p['id']);p['related']=int(p['related'])
points.sort(key=lambda p:p['time'])
starts=[p['time'] for p in points if p['kind']=='BEGIN']
if args.trial is not None:
    if not 0 <= args.trial < len(starts):
        parser.error(f"trial must identify one of the {len(starts)} recorded switches")
    begin = starts[args.trial]
    end = starts[args.trial + 1] if args.trial + 1 < len(starts) else float("inf")
    points = [p for p in points if begin <= p["time"] < end]
    ticks = [t for t in ticks if begin <= float(t["epoch_ms"]) < end]
    output = run / f"flow-trial-{args.trial}"
    output.mkdir(exist_ok=True)
    starts = [begin]
if len(starts) != 1:
    parser.error(f"found {len(starts)} switches; select one with --trial")
start=starts[0]
for p in points:p['ms']=p['time']-start
for t in ticks:t['ms']=float(t['epoch_ms'])-start
counts=Counter(p['kind'] for p in points)
bykind=defaultdict(dict)
for p in points:bykind[p['kind']].setdefault(p['id'],p)
def stats(values):
    a=sorted(values)
    if not a:return {'count':0}
    return dict(count=len(a),mean=statistics.mean(a),p50=a[int((len(a)-1)*.5)],p95=a[int((len(a)-1)*.95)],p99=a[int((len(a)-1)*.99)],max=a[-1])
spans={}
def span(label,a,b):
    values=[]
    for key,x in bykind[a].items():
        y=bykind[b].get(key)
        if y and y['ms']>=x['ms']:values.append(y['ms']-x['ms'])
    spans[label]=stats(values)
for label,a,b in [
 ('server_prepare_queue','S_PREPARE_QUEUE','S_PREPARE_START'),
 ('server_compute','S_PREPARE_START','S_PREPARE_DONE'),
 ('server_result_to_main','S_PREPARE_DONE','S_PREPARE_COMMIT'),
 ('client_content_queue','C_CONTENT_QUEUE','C_CONTENT_START'),
 ('client_content_compute','C_CONTENT_START','C_CONTENT_DONE'),
 ('client_content_to_main','C_CONTENT_DONE','C_CONTENT_COMMIT'),
 ('client_diff_queue','C_DIFF_QUEUE','C_DIFF_START'),
 ('client_diff_compute','C_DIFF_START','C_DIFF_DONE'),
 ('client_diff_to_main','C_DIFF_DONE','C_DIFF_COMMIT'),
 ('client_diff_ready_to_apply','C_DIFF_COMMIT','C_APPLY_READY'),
 ('client_application','C_APPLY_READY','C_DONE')]:span(label,a,b)
send={**bykind['S_SEND'],**bykind['S_SEND_AIR']}
receive=dict(bykind['C_RECEIVE'])
for key,p in bykind['C_RECEIVE_AIR'].items():
    if key not in receive or p['ms']<receive[key]['ms']:receive[key]=p
ready_wait=[];computed_wait=[];delivery=[];apply_wait=[];unmatched=[];lifetimes=[]
release_events={'S_PROGRESS_DRAIN','S_ADMITTED'}
drains=[p for p in points if p['kind'] in release_events]
# Watermarks must advance; retain a repeated receipt's first release.
watermarks=[];release_times=[]
for p in drains:
    if not watermarks or p['id']>watermarks[-1]:watermarks.append(p['id']);release_times.append(p['ms'])
credit_wait=[]
for seq,p in send.items():
    recv=receive.get(seq);done=bykind['C_DONE'].get(seq);assignment=bykind['S_ASSIGN'].get(seq)
    job=assignment['related'] if assignment else 0
    ready=bykind['S_PREPARE_COMMIT'].get(job)
    if ready:ready_wait.append(p['ms']-ready['ms'])
    computed=bykind['S_PREPARE_DONE'].get(job)
    if computed:computed_wait.append(p['ms']-computed['ms'])
    if recv:delivery.append(recv['ms']-p['ms'])
    if recv and done:apply_wait.append(done['ms']-recv['ms'])
    if not done:unmatched.append(seq)
    if done:
        i=bisect.bisect_left(watermarks,seq)
        if i<len(watermarks):credit_wait.append(release_times[i]-done['ms'])
    lifetimes.append(dict(sequence=seq,section=p['section'],job=job,sendMs=p['ms'],receiveMs=recv['ms'] if recv else None,doneMs=done['ms'] if done else None))
spans.update(server_ready_to_send=stats(ready_wait),server_computed_to_send=stats(computed_wait),send_to_client_main=stats(delivery),client_received_to_done=stats(apply_wait),done_to_credit_release=stats(credit_wait))
for label,a,b in [('wire_to_packet','S_SEND','C_PACKET'),('packet_to_client_main','C_PACKET','C_RECEIVE'),
                  ('client_content_ready_to_diff','C_CONTENT_COMMIT','C_DIFF_QUEUE')]:span(label,a,b)
first_last={kind:dict(first=min(p['ms'] for p in points if p['kind']==kind),last=max(p['ms'] for p in points if p['kind']==kind)) for kind in counts}
end=first_last['C_DONE']['last']
tick_summaries={}
for side in ('SERVER','CLIENT'):
    rows=[t for t in ticks if t['side']==side and 0<=t['ms']<=end and int(t['pendingBefore'])>0]
    tick_summaries[side]=dict(passes=len(rows),durationMs=stats([float(t['duration_ms']) for t in rows]),
        completed=stats([int(t['completed']) for t in rows]),zeroCompleted=sum(int(t['completed'])==0 for t in rows),
        readyLeft=sum(int(t['readyAfter'])>0 for t in rows),
        gates={k:sum(float(t[k])>0 if t[k] not in ('true','false') else t[k]=='true' for t in rows) for k in ('slots','window','bytes','limit','compute','timeLimit','scanLimit')})
timeline=[]
for second in range(int(end//1000)+1):
    events=Counter(p['kind'] for p in points if second*1000<=p['ms']<(second+1)*1000)
    timeline.append(dict(second=second,**events))
summary=dict(counts=counts,firstLastMs=first_last,spansMs=spans,ticks=tick_summaries,unmatchedSent=unmatched,scope='One sequence lifecycle per slice, single observer. Distributed/overlapping waits are not additive wall time. Local Netty may bypass codec; send_to_client_main then includes dispatch.')
# The last completing slice explains its own latency, not every earlier slice.
last=max(bykind['C_DONE'].values(),key=lambda p:p['ms']);seq=last['id']
job=bykind['S_ASSIGN'].get(seq,{}).get('related',0)
summary['lastCompletedSlice']=dict(sequence=seq,job=job,events=[
    dict(kind=p['kind'],ms=p['ms'],related=p['related']) for p in points
    if p['id']==seq or job and p['id']==job and p['kind'].startswith('S_PREPARE_')])
summary['completionPaths']=Counter(str(p['related']) for p in points if p['kind']=='C_DONE')
summary['traceCaveats']=['CLIENT passes include frame continuations when enabled, not only game ticks.',
    'A negative done-to-credit interval means intake freed a slot before placement finished.',
    'Content queue-to-start can include rejected submission retries. Hash-shared decode may have a different sequence.',
    'Count/compute/window gates are observed conditions per pass; their counts and parallel waits are not additive time.']
# Reconstruct occupancy from actual bulk sends and cumulative releases. Ordinary
# capacity is 128 in these recorded default/short-diff runs. Keep air and manifests
# out of this calculation; they do not consume the same ordinary window.
ordinary={seq:p for seq,p in bykind['S_SEND'].items() if seq in bykind['S_ASSIGN']}
if ordinary:
    last_send=max(p['ms'] for p in ordinary.values());active={};releases={}
    previous=0.0;full=occupied=held=0.0
    for p in points:
        now=min(p['ms'],last_send);elapsed=max(0,now-previous)
        full+=elapsed if len(active)>=128 else 0
        occupied+=elapsed*len(active)
        held+=elapsed*sum(bykind['C_DONE'].get(seq,{}).get('ms',float('inf'))<=previous for seq in active)
        previous=now
        if p['kind']=='S_SEND' and p['id'] in ordinary:active[p['id']]=p['ms']
        elif p['kind'] in release_events:
            for seq in list(active):
                if seq<=p['id']:releases[seq]=p['ms'];del active[seq]
    summary['ordinaryWindow']=dict(ordinarySent=len(ordinary),sendPhaseMillis=last_send,
        fullMillis=full,meanUnreleased=occupied/last_send,meanCompletedStillHeld=held/last_send,
        sendToReleaseMs=stats([releases[seq]-p['ms'] for seq,p in ordinary.items() if seq in releases]),
        doneToReleaseMs=stats([releases[seq]-bykind['C_DONE'][seq]['ms'] for seq in ordinary if seq in releases and seq in bykind['C_DONE']]))
(output/'flow-summary.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
(output/'flow-lifetimes.json').write_text(json.dumps(lifetimes,ensure_ascii=False),encoding='utf-8')
(output/'flow-timeline.json').write_text(json.dumps(timeline,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(summary,ensure_ascii=False,indent=2))
