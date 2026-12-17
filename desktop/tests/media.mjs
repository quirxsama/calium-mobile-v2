import {test} from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';

const script = readFileSync(new URL('../web/media.js', import.meta.url), 'utf8');
test('MPRIS controls only the watch video and reports no metadata', async () => {
  const events = {}, messages = [];
  const video = {
    paused:true, currentTime:22, pause(){this.paused=true}, async play(){this.paused=false},
  };
  const window = {addEventListener(name,cb){events[name]=cb},ipc:{postMessage(raw){messages.push(JSON.parse(raw))}}};
  const location = {origin:'https://calium.fun', pathname:'/anime/123'};
  const document = {querySelector:()=>video,addEventListener(name,cb){events[name]=cb}};
  vm.runInNewContext(script,{window,top:window,location,document});
  window.caliumMedia('play');
  assert.equal(video.paused,true);
  location.pathname='/izle/123/42';
  window.caliumMedia('toggle');
  assert.equal(video.paused,false);
  video.readyState=4;
  video.currentSrc='https://calium.fun/api/anizium/asset?url=private';
  events.playing({target:video});
  assert.equal(window.caliumDownloadSource()[0],location.pathname);
  location.pathname='/izle/123/43';
  assert.equal(window.caliumDownloadSource(),null);
  events.pause({target:{}});
  window.caliumMedia('pause');
  assert.equal(video.paused,true);
  events.pause({target:video});
  window.caliumMedia('stop');
  assert.equal(video.currentTime,0);
  assert.deepEqual(messages,[{kind:'media',playing:true},{kind:'media',playing:false},{kind:'media',playing:null}]);
});
