"""A new Task Center process with no game, file, network, or input operation."""
from templates import SRC,ROOT
import json,copy
def build(load,helper,arrange):
    base=load(SRC/'base.json')
    nodes=base['contents'][-1]['config']['children']
    begin=helper(nodes,'Create disposable test digits',"return {digits:'1234567890.60'};",[],'digits')
    command=copy.deepcopy(nodes[3])
    command['config'].update(variable='result',description='Check placeholder expansion and device tools',content="""case '${digits}' in
 1234567890.60) : ;;
 *) echo NO_SUBSTITUTION; exit 0 ;;
esac
for tool in curl gzip flock screencap od awk sha256sum; do
 command -v "$tool" >/dev/null 2>&1 || { echo MISSING_TOOL;exit 0; }
done
echo 'INTERPOLATION_OK'""")
    confirm=helper(nodes,'Require a matching result',"""if(String(get('result')||'').trim()!=='INTERPOLATION_OK')throw new Error('Unsupported VMOS runtime');
return {passed:'YES'};""",['result'],'passed')
    msg=copy.deepcopy(nodes[6])
    msg['config']['message']='VMOS runtime probe ${result}'
    base['contents']=[begin,command,msg,confirm]
    arrange(base['contents'])
    (ROOT/'flows'/'RuntimeCheck.json').write_text(json.dumps(base,ensure_ascii=False,indent=2)+'\n')
