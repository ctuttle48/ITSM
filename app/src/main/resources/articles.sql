insert into work(id,kind,title,requester,team,owner,service,state,priority,created,updated,data)
select 'KB-'||lpad(nextval('work_seq')::text,6,'0'),'KB',title,'tech','IT','tech','Workplace','Published','P4',now(),now(),
 jsonb_build_object('revision',1,'article',body,'audience',audience,'published',jsonb_build_object('title',title,'article',body,'audience',audience,'revision',1))
from (values ('How do I connect to the VPN?', 'Check your internet connection. Select the company profile in the VPN client on your managed device. Only approve prompts you initiated.', 'All'),
 ('How do I reset my password?', 'Use your official sign-in page or contact the internal help desk. Never share verification codes.', 'All'),
 ('How do I report suspicious email?', 'Leave links and attachments unopened and use the mail client report option.', 'All'),
 ('How do I use a second screen?', 'Check power and cables. On Windows use Windows + P to choose Extend.', 'All'),
 ('How do I request access?', 'Ask the service owner about the approval process before requesting access.', 'All'),
 ('Why is my headset silent?', 'Check the mute switch and choose the headset for input and output.', 'All'),
 ('Internal triage procedure','Contact the on-call lead for urgent outages.','IT')) seeds(title,body,audience)
 where exists (select 1 from people where id='tech' and email='tech@example.test');
insert into revisions select id,1,data->'published',requester,created from work where kind='KB' and data?'published';
