package com.velocity.browser.privacy

/**
 * Generates a lightweight, crash-safe document-start JavaScript protection layer that runs before
 * page scripts execute (via WebViewCompat.addDocumentStartJavaScript with onPageStarted fallback).
 *
 * Defends against:
 * - Canvas 2D / WebGL / AudioContext fingerprinting (deterministic per-session subtle noise + vendor spoofing)
 * - Hardware/navigator entropy leaks (CPU cores, device memory, webdriver, sendBeacon telemetry)
 * - WebRTC local & public IP leaks via STUN/TURN (RTCPeerConnection neutralization)
 * - Missing Global Privacy Control (Sec-GPC) / Do Not Track signals and cross-origin referrer leaks
 */
object AntiFingerprintShield {

    fun buildDocumentStartScript(
        sessionSeed: Int,
        antiFingerprintEnabled: Boolean,
        webrtcBlockEnabled: Boolean,
        gpcEnabled: Boolean
    ): String? {
        if (!antiFingerprintEnabled && !webrtcBlockEnabled && !gpcEnabled) return null
        val seed = (sessionSeed and 0x7FFF).coerceAtLeast(1)

        val sb = StringBuilder(2800)
        sb.append("(function(){'use strict';")
        sb.append("if(window.__velocityGhostReady)return;window.__velocityGhostReady=1;")

        if (gpcEnabled) {
            sb.append(
                """
                try{Object.defineProperty(navigator,'globalPrivacyControl',{get:function(){return true;},configurable:true});}catch(e){}
                try{Object.defineProperty(navigator,'doNotTrack',{get:function(){return '1';},configurable:true});}catch(e){}
                try{
                  if(document.referrer){
                    var refHost=new URL(document.referrer).hostname.replace(/^www\./,'');
                    var curHost=location.hostname.replace(/^www\./,'');
                    var refBase=refHost.split('.').slice(-2).join('.');
                    var curBase=curHost.split('.').slice(-2).join('.');
                    if(refBase&&curBase&&refBase!==curBase){
                      Object.defineProperty(document,'referrer',{get:function(){return '';},configurable:true});
                    }
                  }
                }catch(e){}
                try{
                  if(document.head&&!document.querySelector('meta[name="referrer"]')){
                    var m=document.createElement('meta');m.name='referrer';m.content='same-origin';document.head.appendChild(m);
                  }
                }catch(e){}
                """.trimIndent()
            )
        }

        if (webrtcBlockEnabled) {
            sb.append(
                """
                try{
                  var blockRtc=function(){throw new DOMException('WebRTC blocked by Velocity Ghost Privacy','NotAllowedError');};
                  ['RTCPeerConnection','webkitRTCPeerConnection','mozRTCPeerConnection'].forEach(function(k){
                    if(k in window){
                      Object.defineProperty(window,k,{get:function(){return blockRtc;},set:function(){},configurable:true});
                    }
                  });
                  if(navigator.mediaDevices&&navigator.mediaDevices.enumerateDevices){
                    navigator.mediaDevices.enumerateDevices=function(){return Promise.resolve([]);};
                  }
                }catch(e){}
                """.trimIndent()
            )
        }

        if (antiFingerprintEnabled) {
            sb.append(
                """
                var vSeed=$seed;
                function vNoise(i){var x=Math.sin(vSeed+i*12.9898)*43758.5453;return (x-Math.floor(x));}
                try{
                  Object.defineProperty(navigator,'hardwareConcurrency',{get:function(){return 4;},configurable:true});
                  Object.defineProperty(navigator,'deviceMemory',{get:function(){return 4;},configurable:true});
                  Object.defineProperty(navigator,'webdriver',{get:function(){return false;},configurable:true});
                  if(navigator.sendBeacon){navigator.sendBeacon=function(){return true;};}
                }catch(e){}
                try{
                  var origGetImageData=CanvasRenderingContext2D.prototype.getImageData;
                  CanvasRenderingContext2D.prototype.getImageData=function(x,y,w,h){
                    var img=origGetImageData.apply(this,arguments);
                    var d=img.data;
                    var step=Math.max(4,Math.floor(d.length/64)*4);
                    for(var i=0;i<d.length;i+=step){d[i]=Math.min(255,Math.max(0,d[i]+(vNoise(i)>0.5?1:-1)));}
                    return img;
                  };
                  var origToDataURL=HTMLCanvasElement.prototype.toDataURL;
                  HTMLCanvasElement.prototype.toDataURL=function(){
                    try{
                      if(this.width>0&&this.height>0&&this.width<2048&&this.height<2048){
                        var c=document.createElement('canvas');c.width=this.width;c.height=this.height;
                        var ctx=c.getContext('2d');
                        if(ctx){
                          ctx.drawImage(this,0,0);
                          var px=origGetImageData.call(ctx,0,0,1,1);
                          px.data[0]=(px.data[0]^(vSeed&1));
                          ctx.putImageData(px,0,0);
                          return origToDataURL.apply(c,arguments);
                        }
                      }
                    }catch(e){}
                    return origToDataURL.apply(this,arguments);
                  };
                }catch(e){}
                try{
                  function patchWebGL(proto){
                    if(!proto||!proto.getParameter)return;
                    var orig=proto.getParameter;
                    proto.getParameter=function(p){
                      if(p===37445)return 'Generic Vendor';
                      if(p===37446)return 'Generic Renderer';
                      return orig.apply(this,arguments);
                    };
                  }
                  if(window.WebGLRenderingContext)patchWebGL(WebGLRenderingContext.prototype);
                  if(window.WebGL2RenderingContext)patchWebGL(WebGL2RenderingContext.prototype);
                }catch(e){}
                try{
                  if(window.AudioBuffer&&AudioBuffer.prototype.getChannelData){
                    var origAudio=AudioBuffer.prototype.getChannelData;
                    AudioBuffer.prototype.getChannelData=function(){
                      var arr=origAudio.apply(this,arguments);
                      var step=Math.max(1,Math.floor(arr.length/32));
                      for(var i=0;i<arr.length;i+=step){arr[i]=arr[i]+(vNoise(i)-0.5)*1e-7;}
                      return arr;
                    };
                  }
                }catch(e){}
                """.trimIndent()
            )
        }

        sb.append("})();")
        return sb.toString()
    }
}
