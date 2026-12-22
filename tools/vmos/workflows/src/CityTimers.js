// Only read the two named rows. Never enter a building or research screen.
 var folded=match('fold');
 if(s==='start'&&map&&!folded)return out('town','ENTER_CITY',648,1210);
 if((s==='start'||s==='town')&&town&&!folded&&match('side'))return out('panel','OPEN_SIDEBAR',16,548);
 if((s==='start'||s==='panel')&&folded&&!match('cityTab')&&(match('dailyTab')||match('wildActive')))return out('city','CITY_TAB',73,269);
 if(s==='back'&&town&&!folded)return end('CITY_VERIFIED');
 if(s==='exit'&&town&&!folded)return end('NO_TIMER_UPDATE');
 if(s==='back'||s==='exit')return end('PANEL_NOT_CLOSED');
 if(!(folded&&match('cityTab')&&match('buildHead')&&match('techHead')))return end('NO_VERIFIED_CITY_PANEL');
 if(!(match('embassy')&&match('formation')&&match('buildArrow')&&match('techArrow')))
   return out('exit','CIVIC_ROWS_CHANGED',464,548);
 var at=Number(p[3]),text=String(get('countdowns')||''),times=text.split('.'),parts=s.split('/');
 var left=Number(times[1]),right=Number(times[2]);
 if(!/^\d{10}\.\d{1,6}\.\d{1,6}$/.test(text)||times[0]!==p[3]||!(left>0&&left<864000&&right>0&&right<864000))
    return out('exit','UNREADABLE_DURATIONS',464,548);
 if(parts[0]==='again'){
  if(!/^again\/\d{10}\/\d{10}\/\d{10}$/.test(s)||at-Number(parts[1])<1||at-Number(parts[1])>45||
     Math.abs(at+left-Number(parts[2]))>3||Math.abs(at+right-Number(parts[3]))>3)
    return out('exit','DURATION_CHANGED',464,548);
  return out('back','UTC_EMBASSY_'+Math.max(at+left,Number(parts[2]))+'_DEFENSIVE_FORMATIONS_V_'+Math.max(at+right,Number(parts[3])),464,548);
 }
 if(/^(start|town|panel|city)$/.test(s))return out('again/'+at+'/'+(at+left)+'/'+(at+right),'RECHECK_CIVIC_TIMERS');
