(async function(){
  try {
    const app = new PIXI.Application({autoStart:true, resizeTo:window, backgroundAlpha:0, antialias:true});
    document.body.appendChild(app.view);
    const url = new URLSearchParams(location.search).get("model");
    const actor = await PIXI.live2d.Live2DModel.from("/data/"+url);
    app.stage.addChild(actor);
    actor.anchor.set(.5, .5);
    function fit(){
      actor.scale.set(1);
      actor.scale.set(Math.min(innerWidth/actor.width, innerHeight/actor.height));
      actor.position.set(innerWidth/2, innerHeight/2);
    }
    fit();
    window.addEventListener("resize",fit);
    actor.on("hit", ()=> actor.motion("TapBody"));
    document.title="ready";
  }catch(e){document.title="failed"}
})();
