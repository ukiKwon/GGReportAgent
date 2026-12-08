@echo off
rem Demo sample data: evs_sample.cmd check|apply|undo [options]. Set NODE to a node.exe path if node is not on PATH.
if not defined NODE set "NODE=node"
"%NODE%" "%~dp0evs_sample.mjs" %*
