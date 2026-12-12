package com.genimport.parser.ui.backgrounds

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import com.genimport.parser.ui.theme.ArenaDesign
import com.genimport.parser.ui.theme.ArenaPalette
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ЛАБОРАТОРИЯ ФОНОВ — AGSL-ШЕЙДЕРЫ (2 движка, API 33+).
 *
 * [ExposureEngine] — экспозиция: пятнадцать световых зон с ink-растром,
 *   45 узлов, дышащая калибровка, вспышка от встряски.
 * [PhaseShiftEngine] — фазовый сдвиг: фасеточные грани с тональным сдвигом,
 *   развертка веером, реакция на наклон и касание.
 *
 * Оба движка построены по одной схеме:
 *
 *  - на API 33+ рисует AGSL-шейдер через `RuntimeShader` → `ShaderBrush`.
 *    Один `drawRect(brush)` на кадр, вся математика на GPU;
 *  - на API < 33 шейдера нет — включается CPU-фолбэк: тот же узор
 *    (пятна / фасетки) рисуется вручную через `drawCircle` / `drawPath`
 *    по предвычисленным массивам состояния. Фолбэк обязан выглядеть
 *    родственно шейдеру, а не «заглушкой».
 *
 * `RuntimeShader` появился в API 33, поэтому вложенный класс [Gpu]
 * помечен `@RequiresApi(33)` и создаётся только при
 * `Build.VERSION.SDK_INT >= 33`. Поле `backend` равно null на старых
 * устройствах, и это нормальный, а не аварийный путь.
 *
 * Цвета шейдера приходят uniform-ами из текущей палитры: bg / container /
 * accent / secondary / peak / gold. Смена темы на лету подхватывается
 * сравнением ссылки на [ArenaPalette] — повторно цвет не пересчитывается.
 * Значение `glow` тоже уходит в шейдер: неоновая тема усиливает ореол.
 */

internal class ExposureEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private var w = 0f
    private var h = 0f
    private var k = 1f
    private var next = 28f
    private var kick = 0f
    private var tx = 0f
    private var ty = 0f
    private var breath = .94f
    private var pressed = false
    private var px = 0f
    private var py = 0f
    private val angle = FloatArray(45)
    private val state = FloatArray(45)
    private val old = FloatArray(45)
    private var wash: Brush? = null
    private var palette: ArenaPalette? = null
    private val backend = if (Build.VERSION.SDK_INT >= 33) Gpu() else null

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f || (width == w && height == h)) return
        w = width; h = height; k = width / DEMO_BASE_WIDTH
        if (Build.VERSION.SDK_INT >= 33) backend?.resize(w, h)
        wash = null
    }

    override fun update(motion: BackgroundMotion) {
        if (w <= 0f) return
        val f = motion.frameFactor
        if (motion.time >= next) { kick = .35f; next = motion.time + 31f }
        val impulse = max(kick, motion.impulse)
        kick *= exp(-.08f * f)
        tx = motion.tiltX; ty = motion.tiltY
        breath = .94f + .06f * sin(motion.time * .53f)
        val mx = motion.touchX - px; val my = motion.touchY - py
        val speed = if (pressed) min(1f, sqrt(mx*mx + my*my) / (14f*k)) else 0f
        pressed = motion.hasTouch; px = motion.touchX; py = motion.touchY
        state.copyInto(old)
        for(i in 0 until 45) {
            val ix=i%5; val iy=i/5
            val x=(ix+.5f)/5f; val y=(iy+.5f)/9f
            val dx=px/w-x; val dy=(py/h-y)*h/w
            val touch=if(pressed) exp(-(dx*dx+dy*dy)/.020f) else 0f
            val l=old[if(ix>0)i-1 else i]; val r=old[if(ix<4)i+1 else i]
            val u=old[if(iy>0)i-5 else i]; val b=old[if(iy<8)i+5 else i]
            val adv=(tx*(l-r)+ty*(u-b))*.024f
            val light=.5f+.5f*sin(y*9.5f+x*4.6f+motion.time*.29f)
            val carrier=light*light*light*(.35f+.45f*abs(x-.5f))
            state[i]=(old[i]+f*((l+r+u+b-4f*old[i])*.047f+adv+(carrier-old[i])*.025f+touch*.078f+impulse*.011f*(.5f+.5f*cos(i*2.2f)))).coerceIn(0f,1f)
            angle[i]=state[i]
        }
    }

    override fun draw(scope: DrawScope) {
        if (w <= 0f) return
        val p = ArenaDesign.palette
        if (Build.VERSION.SDK_INT >= 33) {
            val gpu = backend
            if (gpu != null) { gpu.draw(scope,p,angle,breath); return }
        }
        if (wash == null || palette !== p) {
            wash = Brush.radialGradient(listOf(p.accentContainer.atAlpha(.35f),p.background),Offset(w*.91f,h*.38f),w*.66f)
            palette = p
        }
        scope.drawRect(p.background)
        scope.drawRect(checkNotNull(wash))
        for(j in 0 until 460) {
            val x=((j*73)%461)/461f
            val y=((j*113)%463)/463f
            val e=state[(y*9).toInt()*5+(x*5).toInt()]
            val quiet=.35f+abs(x-.5f)*1.3f
            val cutoff=((j*41)%101)/101f
            if(cutoff < e*.7f) scope.drawCircle(p.accent.atAlpha(e*quiet*.49f),max(.5f,k*.84f),Offset(x*w,y*h))
        }
    }

    @RequiresApi(33)
    private class Gpu {
        private val shader = RuntimeShader(AGSL)
        private val brush = ShaderBrush(shader)
        private val names = Array(45) { "g$it" }
        private var palette: ArenaPalette? = null
        fun resize(w: Float,h: Float) { shader.setFloatUniform("res",w,h) }
        fun draw(scope: DrawScope,p: ArenaPalette,a: FloatArray,b: Float) {
            if (palette !== p) {
                shader.setColorUniform("bgColor",p.background.toArgb())
                shader.setColorUniform("containerColor",p.accentContainer.toArgb())
                shader.setColorUniform("accentColor",p.accent.toArgb())
                shader.setColorUniform("secondaryColor",p.accentSecondary.toArgb())
                shader.setColorUniform("peakColor",p.textPrimary.toArgb())
                shader.setColorUniform("goldColor",p.gold.toArgb())
                shader.setFloatUniform("glow",p.glow)
                palette=p
            }
            for(i in 0 until 45) {
                shader.setFloatUniform(names[i],a[i])
            }
            shader.setFloatUniform("breath",b)
            scope.drawRect(brush)
        }
    }
    companion object {
        private const val AGSL = """
uniform float2 res;
uniform float g0;
uniform float g1;
uniform float g2;
uniform float g3;
uniform float g4;
uniform float g5;
uniform float g6;
uniform float g7;
uniform float g8;
uniform float g9;
uniform float g10;
uniform float g11;
uniform float g12;
uniform float g13;
uniform float g14;
uniform float g15;
uniform float g16;
uniform float g17;
uniform float g18;
uniform float g19;
uniform float g20;
uniform float g21;
uniform float g22;
uniform float g23;
uniform float g24;
uniform float g25;
uniform float g26;
uniform float g27;
uniform float g28;
uniform float g29;
uniform float g30;
uniform float g31;
uniform float g32;
uniform float g33;
uniform float g34;
uniform float g35;
uniform float g36;
uniform float g37;
uniform float g38;
uniform float g39;
uniform float g40;
uniform float g41;
uniform float g42;
uniform float g43;
uniform float g44;
layout(color) uniform float4 bgColor;
layout(color) uniform float4 containerColor;
layout(color) uniform float4 accentColor;
layout(color) uniform float4 secondaryColor;
layout(color) uniform float4 peakColor;
layout(color) uniform float4 goldColor;
uniform float glow,breath;
float readDose(int i){
 if(i==0) return g0;
 if(i==1) return g1;
 if(i==2) return g2;
 if(i==3) return g3;
 if(i==4) return g4;
 if(i==5) return g5;
 if(i==6) return g6;
 if(i==7) return g7;
 if(i==8) return g8;
 if(i==9) return g9;
 if(i==10) return g10;
 if(i==11) return g11;
 if(i==12) return g12;
 if(i==13) return g13;
 if(i==14) return g14;
 if(i==15) return g15;
 if(i==16) return g16;
 if(i==17) return g17;
 if(i==18) return g18;
 if(i==19) return g19;
 if(i==20) return g20;
 if(i==21) return g21;
 if(i==22) return g22;
 if(i==23) return g23;
 if(i==24) return g24;
 if(i==25) return g25;
 if(i==26) return g26;
 if(i==27) return g27;
 if(i==28) return g28;
 if(i==29) return g29;
 if(i==30) return g30;
 if(i==31) return g31;
 if(i==32) return g32;
 if(i==33) return g33;
 if(i==34) return g34;
 if(i==35) return g35;
 if(i==36) return g36;
 if(i==37) return g37;
 if(i==38) return g38;
 if(i==39) return g39;
 if(i==40) return g40;
 if(i==41) return g41;
 if(i==42) return g42;
 if(i==43) return g43;
 return g44;
}
float exposure(float2 uv){
 float2 z=clamp(uv*float2(5.0,9.0)-0.5,float2(0.0),float2(4.0,8.0));
 int2 i=int2(floor(z)); int2 j=min(i+int2(1),int2(4,8));
 float2 t=fract(z);t=t*t*(3.0-2.0*t);
 return mix(mix(readDose(i.y*5+i.x),readDose(i.y*5+j.x),t.x),mix(readDose(j.y*5+i.x),readDose(j.y*5+j.x),t.x),t.y);
}
float3 render(float2 uv){
 float e=exposure(uv);
 float quiet=mix(0.36,1.0,smoothstep(0.13,0.48,abs(uv.x-0.5)));
 float a=e*quiet*breath;
 float2 raster=floor(uv*float2(226.0,452.0));
 float threshold=fract(52.9829189*fract(dot(raster,float2(0.06711056,0.00583715))));
 float ink=smoothstep(threshold-0.037,threshold+0.037,a*0.51);
 float v=a*(0.16+ink*0.67);
 float3 col=mix(bgColor.rgb,containerColor.rgb,smoothstep(0.0,0.33,v));
 col=mix(col,accentColor.rgb,smoothstep(0.19,0.70,v)*0.62);
 col=mix(col,secondaryColor.rgb,smoothstep(0.42,0.81,v)*0.53);
 col=mix(col,peakColor.rgb,smoothstep(0.75,0.97,v)*0.35);
 col=mix(col,goldColor.rgb,smoothstep(0.83,0.98,v)*(1.0-smoothstep(0.0,0.01,abs(threshold-0.021)))*0.19);
 return mix(col,accentColor.rgb,clamp(glow*a*a*0.085,0.0,0.17));
}
half4 main(float2 p){ return half4(render(p/res),1.0); }
"""
    }
}

internal fun DrawScope.drawExposurePreview(glow: Float) {
    val p=ArenaDesign.palette
    drawRect(p.background)
    for(i in 0 until 56) {
        val x=((i*17)%59)/59f; val y=((i*23)%61)/61f
        val e=(.5f+.5f*sin(y*9.5f+x*4.6f))*(.45f+abs(x-.5f))
        if(e>.19f) drawCircle(p.accent.atAlpha(e*.65f),min(size.width,size.height)*.032f,Offset(x*size.width,y*size.height))
    }
}

internal class PhaseShiftEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private var w = 0f
    private var h = 0f
    private var k = 1f
    private var next = 28f
    private var kick = 0f
    private var tx = 0f
    private var ty = 0f
    private var breath = .94f
    private var pressed = false
    private var px = 0f
    private var py = 0f
    private val angle = FloatArray(32)
    private val state = FloatArray(32) { bias(it) }
    private val old = FloatArray(32)
    private fun bias(i: Int): Float { val a = .5f+.5f*sin(i*1.68f); return .19f+.67f*a*a*a }
    private val facet = androidx.compose.ui.graphics.Path()
    private val memory = FloatArray(32)
    private val tonal = FloatArray(32)
    private var wash: Brush? = null
    private var palette: ArenaPalette? = null
    private val backend = if (Build.VERSION.SDK_INT >= 33) Gpu() else null

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f || (width == w && height == h)) return
        w = width; h = height; k = width / DEMO_BASE_WIDTH
        if (Build.VERSION.SDK_INT >= 33) backend?.resize(w, h)
        wash = null
    }

    override fun update(motion: BackgroundMotion) {
        if (w <= 0f) return
        val f = motion.frameFactor
        if (motion.time >= next) { kick = .35f; next = motion.time + 31f }
        val impulse = max(kick, motion.impulse)
        kick *= exp(-.08f * f)
        tx = motion.tiltX; ty = motion.tiltY
        breath = .94f + .06f * sin(motion.time * .53f)
        val mx = motion.touchX - px; val my = motion.touchY - py
        val speed = if (pressed) min(1f, sqrt(mx*mx + my*my) / (14f*k)) else 0f
        pressed = motion.hasTouch; px = motion.touchX; py = motion.touchY
        state.copyInto(old)
        for (i in 0 until 32) {
            val j=i*3
            val x=SEED[j]; val y=SEED[j+1]
            val dx=(px-x*w)/k; val dy=(py-y*h)/k
            val contact=if(pressed) max(0f,1f-sqrt(dx*dx+dy*dy)/66f) else 0f
            memory[i]=max(memory[i]*exp(-.018f*f),contact*(.91f+speed*.19f))
            val n=old[if(i%4>0)i-1 else i]+old[if(i%4<3)i+1 else i]+old[if(i>=4)i-4 else i]+old[if(i<28)i+4 else i]
            val b=bias(i)
            val drive=b*.65f+n*.0875f+memory[i]*1.8f+impulse*.25f*cos(i*.7f)+.085f*(tx*(x-.5f)+ty*(y-.5f))
            val goal=if(drive>(if(old[i]>.55f) .49f else .59f)) 1f else b*.78f
            state[i]+=(goal-state[i])*.061f*f
            angle[i]+=(state[i]-angle[i])*.13f*f
            tonal[i]=angle[i]
        }
    }

    override fun draw(scope: DrawScope) {
        if (w <= 0f) return
        val p = ArenaDesign.palette
        if (Build.VERSION.SDK_INT >= 33) {
            val gpu = backend
            if (gpu != null) { gpu.draw(scope,p,angle,tx,ty,breath,32); return }
        }
        if (wash == null || palette !== p) {
            wash = Brush.radialGradient(listOf(p.accentContainer.atAlpha(.35f),p.background),Offset(w*.91f,h*.38f),w*.66f)
            palette = p
        }
        scope.drawRect(p.background)
        scope.drawRect(checkNotNull(wash))
        for(i in 31 downTo 0) {
            val j=i*3; val depth=if(i<5) 1f else if(i<19) .57f else .24f
            val x=SEED[j]*w+tx*.009f*w*depth; val y=SEED[j+1]*h+ty*.009f*w*depth
            val r=SEED[j+2]*w
            
            facet.rewind()
            facet.moveTo(x-r*1.18f,y-r*.77f)
            facet.lineTo(x+r*.77f,y-r*.89f)
            facet.lineTo(x+r*1.15f,y+r*.61f)
            facet.lineTo(x-r*.72f,y+r*.91f)
            facet.close()
            scope.drawPath(facet,p.accentContainer.atAlpha(.35f+tonal[i]*.55f))
        }
    }

    @RequiresApi(33)
    private class Gpu {
        private val shader = RuntimeShader(AGSL)
        private val brush = ShaderBrush(shader)
        private val names = Array(32) { "g$it" }
        private var palette: ArenaPalette? = null
        fun resize(w: Float,h: Float) { shader.setFloatUniform("res",w,h) }
        fun draw(scope: DrawScope,p: ArenaPalette,a: FloatArray,tx: Float,ty: Float,b: Float,n: Int) {
            if (palette !== p) {
                shader.setColorUniform("bgColor",p.background.toArgb())
                shader.setColorUniform("containerColor",p.accentContainer.toArgb())
                shader.setColorUniform("accentColor",p.accent.toArgb())
                shader.setColorUniform("secondaryColor",p.accentSecondary.toArgb())
                shader.setColorUniform("peakColor",p.textPrimary.toArgb())
                shader.setColorUniform("goldColor",p.gold.toArgb())
                shader.setFloatUniform("glow",p.glow)
                palette=p
            }
            for(i in 0 until n) {
                val j=i*3
                shader.setFloatUniform(names[i], SEED[j],SEED[j+1],SEED[j+2],a[i])
            }
            shader.setFloatUniform("tilt",tx,ty)
            shader.setFloatUniform("breath",b)
            scope.drawRect(brush)
        }
    }
    companion object {
        private val SEED = floatArrayOf(0.125f, 0.08375f, 0.0545f, 0.33966f, 0.05177f, 0.04841f, 0.59189f, 0.05208f, 0.06484f, 0.87931f, 0.08375f, 0.04306f, 0.16215f, 0.17647f, 0.06356f, 0.4055f, 0.17739f, 0.05056f, 0.61643f, 0.20874f, 0.05212f, 0.83647f, 0.17616f, 0.06248f, 0.09746f, 0.30271f, 0.04334f, 0.38773f, 0.33372f, 0.06544f, 0.66447f, 0.30086f, 0.0471f, 0.89925f, 0.30303f, 0.05611f, 0.10826f, 0.4587f, 0.05917f, 0.33506f, 0.42556f, 0.04497f, 0.60432f, 0.42835f, 0.06599f, 0.89556f, 0.45867f, 0.04453f, 0.16495f, 0.55027f, 0.05991f, 0.39187f, 0.55367f, 0.05528f, 0.60086f, 0.58364f, 0.04776f, 0.83551f, 0.54998f, 0.06515f, 0.11214f, 0.679f, 0.04317f, 0.40243f, 0.7086f, 0.06306f, 0.66357f, 0.67469f, 0.05131f, 0.88371f, 0.67933f, 0.05136f, 0.09459f, 0.83356f, 0.06303f, 0.3378f, 0.79941f, 0.04318f, 0.62055f, 0.80466f, 0.06517f, 0.90803f, 0.83351f, 0.04772f, 0.1604f, 0.92413f, 0.05533f, 0.37514f, 0.92999f, 0.05987f, 0.58973f, 0.95845f, 0.04456f, 0.84181f, 0.92385f, 0.06599f)
        private const val AGSL = """
uniform float2 res;
uniform float4 g0;
uniform float4 g1;
uniform float4 g2;
uniform float4 g3;
uniform float4 g4;
uniform float4 g5;
uniform float4 g6;
uniform float4 g7;
uniform float4 g8;
uniform float4 g9;
uniform float4 g10;
uniform float4 g11;
uniform float4 g12;
uniform float4 g13;
uniform float4 g14;
uniform float4 g15;
uniform float4 g16;
uniform float4 g17;
uniform float4 g18;
uniform float4 g19;
uniform float4 g20;
uniform float4 g21;
uniform float4 g22;
uniform float4 g23;
uniform float4 g24;
uniform float4 g25;
uniform float4 g26;
uniform float4 g27;
uniform float4 g28;
uniform float4 g29;
uniform float4 g30;
uniform float4 g31;
layout(color) uniform float4 bgColor;
layout(color) uniform float4 containerColor;
layout(color) uniform float4 accentColor;
layout(color) uniform float4 secondaryColor;
layout(color) uniform float4 peakColor;
layout(color) uniform float4 goldColor;
uniform float2 tilt;
uniform float glow,breath;
float4 readGrain(int i){
 if(i==0) return g0;
 if(i==1) return g1;
 if(i==2) return g2;
 if(i==3) return g3;
 if(i==4) return g4;
 if(i==5) return g5;
 if(i==6) return g6;
 if(i==7) return g7;
 if(i==8) return g8;
 if(i==9) return g9;
 if(i==10) return g10;
 if(i==11) return g11;
 if(i==12) return g12;
 if(i==13) return g13;
 if(i==14) return g14;
 if(i==15) return g15;
 if(i==16) return g16;
 if(i==17) return g17;
 if(i==18) return g18;
 if(i==19) return g19;
 if(i==20) return g20;
 if(i==21) return g21;
 if(i==22) return g22;
 if(i==23) return g23;
 if(i==24) return g24;
 if(i==25) return g25;
 if(i==26) return g26;
 if(i==27) return g27;
 if(i==28) return g28;
 if(i==29) return g29;
 if(i==30) return g30;
 return g31;
}
float3 render(float2 uv){
 float2 a=float2(1.0,res.y/res.x);
 float2 v=uv*float2(4.0,8.0);
 int2 cell=int2(floor(v));
 float best=9.0,second=9.0;
 float4 g=float4(0.0);
 for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){
   int2 ij=clamp(cell+int2(x,y),int2(0),int2(3,7));
   if(ij.x!=cell.x+x || ij.y!=cell.y+y) continue;
   int idx=ij.y*4+ij.x;
   float4 h=readGrain(idx);
   float2 p=(uv-h.xy)*a;
   float d=dot(p,p)*(0.75+h.z*4.0);
   if(d<best){second=best;best=d;g=h;}else{second=min(second,d);}
 }
 float2 q=(uv-g.xy)*a;
 float facet=clamp(0.48+q.x*2.8-q.y*2.2,0.0,1.0);
 float phase=clamp(g.w,0.0,1.0);
 float mirror=smoothstep(0.25,0.83,phase);
 float edge=smoothstep(0.0,0.006,second-best);
 float texture=0.81+0.19*sin((q.x+q.y*0.24)*318.0+g.z*89.0);
 float light=clamp(1.0-abs(uv.y-0.56+uv.x*0.39+tilt.x*0.04)*2.2,0.0,1.0);
 float quiet=mix(0.38,1.0,smoothstep(0.17,0.49,abs(uv.x-0.5)));
 float v0=(0.04+facet*(0.07+0.54*mirror)*light)*texture*edge*quiet*breath;
 v0+=(1.0-edge)*facet*mirror*(0.025+glow*0.07)*quiet;
 float3 col=mix(bgColor.rgb,containerColor.rgb,smoothstep(0.0,0.18,v0));
 col=mix(col,accentColor.rgb,smoothstep(0.13,0.58,v0)*0.66);
 col=mix(col,secondaryColor.rgb,smoothstep(0.37,0.73,v0)*0.59);
 col=mix(col,peakColor.rgb,smoothstep(0.65,0.86,v0)*0.5);
 return mix(col,goldColor.rgb,smoothstep(0.92,1.0,mirror)*smoothstep(0.67,0.79,facet)*(1.0-edge)*0.08*quiet);
}
half4 main(float2 p){ return half4(render(p/res),1.0); }
"""
    }
}

internal fun DrawScope.drawPhaseShiftPreview(glow: Float) {
    val p=ArenaDesign.palette
    drawRect(p.background)
    val path=androidx.compose.ui.graphics.Path()
    for(i in 0 until 5) {
        val x=size.width*(.13f+i*.18f); val y=size.height*(.43f+.18f*(i%2))
        val r=size.width*.115f
        path.rewind(); path.moveTo(x-r,y-r*.7f); path.lineTo(x+r*.8f,y-r)
        path.lineTo(x+r,y+r*.55f); path.lineTo(x-r*.8f,y+r); path.close()
        drawPath(path,if(i==1 || i==2) p.accent.atAlpha(.38f+min(glow,.8f)*.12f) else p.accentContainer)
    }
}
